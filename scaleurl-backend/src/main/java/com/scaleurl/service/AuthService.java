package com.scaleurl.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.request.LoginRequest;
import com.scaleurl.dto.request.RegisterRequest;
import com.scaleurl.dto.response.AuthResponse;
import com.scaleurl.entity.RefreshToken;
import com.scaleurl.entity.Role;
import com.scaleurl.entity.User;
import com.scaleurl.entity.UserPreferences;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.UserPreferencesRepository;
import com.scaleurl.repository.UserRepository;
import com.scaleurl.security.JwtService;
import com.scaleurl.service.TokenService.IssuedToken;
import com.scaleurl.util.UserAgentParser;

import io.micrometer.core.instrument.MeterRegistry;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** Result for the controller: the body plus the refresh token destined for the cookie. */
    public record AuthResult(AuthResponse response, String refreshToken, boolean persistentCookie) {
    }

    private final UserRepository users;
    private final UserPreferencesRepository preferences;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenService tokenService;
    private final AccountService accountService;
    private final AuditService auditService;
    private final AppProperties properties;
    private final MeterRegistry meterRegistry;
    /** Hash of a random value: lets unknown-email logins spend the same BCrypt time as real ones. */
    private final String timingDummyHash;

    public AuthService(UserRepository users, UserPreferencesRepository preferences, PasswordEncoder passwordEncoder,
                       JwtService jwtService, TokenService tokenService, AccountService accountService,
                       AuditService auditService, AppProperties properties, MeterRegistry meterRegistry) {
        this.users = users;
        this.preferences = preferences;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenService = tokenService;
        this.accountService = accountService;
        this.auditService = auditService;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.timingDummyHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    static void checkBcryptLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Password is too long (max 72 bytes)");
        }
    }

    @Transactional
    public AuthResult register(RegisterRequest request, String userAgent) {
        String email = normalizeEmail(request.email());
        checkBcryptLength(request.password());
        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        User user;
        try {
            user = users.saveAndFlush(new User(request.name().strip(), email,
                    passwordEncoder.encode(request.password()), Role.USER));
        } catch (DataIntegrityViolationException e) {
            // Two concurrent registrations for one email: the unique constraint decides.
            throw emailTaken();
        }
        preferences.save(new UserPreferences(user.getId(), (short) properties.shortCode().defaultLength()));
        auditService.record(user.getId(), "USER_REGISTERED", "USER", user.getId(), null);
        log.info("User registered id={}", user.getId());
        meterRegistry.counter("scaleurl.auth.events", "type", "register").increment();
        return startSession(user, userAgent, false);
    }

    @Transactional
    public AuthResult login(LoginRequest request, String userAgent) {
        String email = normalizeEmail(request.email());
        User user = users.findByEmail(email).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.password(), timingDummyHash);
            throw invalidCredentials();
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw invalidCredentials();
        }
        if (!user.isEnabled()) {
            meterRegistry.counter("scaleurl.auth.events", "type", "login_disabled").increment();
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED, "This account has been disabled. Contact support.");
        }
        meterRegistry.counter("scaleurl.auth.events", "type", "login").increment();
        return startSession(user, userAgent, request.rememberMe());
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new ApiException(ErrorCode.SESSION_EXPIRED, "No active session");
        }
        IssuedToken issued = tokenService.rotate(rawRefreshToken);
        User user = users.findById(issued.token().getUserId())
                .orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED, "No active session"));
        if (!user.isEnabled()) {
            tokenService.revokeFamily(issued.token().getFamilyId(), RefreshToken.REASON_REVOKED);
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED, "This account has been disabled. Contact support.");
        }
        return result(user, issued);
    }

    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            tokenService.endSession(rawRefreshToken);
        }
    }

    private AuthResult startSession(User user, String userAgent, boolean rememberMe) {
        IssuedToken issued = tokenService.startSession(user.getId(), deviceLabel(userAgent), rememberMe);
        return result(user, issued);
    }

    private AuthResult result(User user, IssuedToken issued) {
        String accessToken = jwtService.issueAccessToken(user, issued.token().getFamilyId());
        AuthResponse body = new AuthResponse(accessToken, "Bearer", jwtService.accessTokenTtlSeconds(),
                accountService.toResponse(user));
        return new AuthResult(body, issued.rawToken(), issued.token().isRememberMe());
    }

    static String deviceLabel(String userAgent) {
        UserAgentParser.ParsedUserAgent ua = UserAgentParser.parse(userAgent);
        if (ua.browser().equals("Other") && ua.operatingSystem().equals(UserAgentParser.UNKNOWN)) {
            return "Unknown device";
        }
        return ua.browser() + " on " + ua.operatingSystem();
    }

    private ApiException invalidCredentials() {
        meterRegistry.counter("scaleurl.auth.events", "type", "login_failed").increment();
        log.info("Authentication failed: invalid credentials");
        return new ApiException(ErrorCode.INVALID_CREDENTIALS, "Incorrect email or password");
    }

    private static ApiException emailTaken() {
        return new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "An account with this email already exists");
    }
}
