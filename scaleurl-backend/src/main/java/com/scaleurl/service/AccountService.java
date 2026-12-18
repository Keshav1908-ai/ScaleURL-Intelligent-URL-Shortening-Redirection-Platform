package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.request.ChangePasswordRequest;
import com.scaleurl.dto.request.UpdatePreferencesRequest;
import com.scaleurl.dto.request.UpdateProfileRequest;
import com.scaleurl.dto.response.NotificationResponse;
import com.scaleurl.dto.response.PreferencesResponse;
import com.scaleurl.dto.response.SessionResponse;
import com.scaleurl.dto.response.UserResponse;
import com.scaleurl.entity.RefreshToken;
import com.scaleurl.entity.Url;
import com.scaleurl.entity.User;
import com.scaleurl.entity.UserPreferences;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.repository.RefreshTokenRepository;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.repository.UserPreferencesRepository;
import com.scaleurl.repository.UserRepository;
import com.scaleurl.security.AuthUser;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final UserRepository users;
    private final UserPreferencesRepository preferences;
    private final RefreshTokenRepository refreshTokens;
    private final UrlRepository urls;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AuditService auditService;
    private final AppProperties properties;
    private final Clock clock;

    public AccountService(UserRepository users, UserPreferencesRepository preferences,
                          RefreshTokenRepository refreshTokens, UrlRepository urls, PasswordEncoder passwordEncoder,
                          TokenService tokenService, AuditService auditService, AppProperties properties, Clock clock) {
        this.users = users;
        this.preferences = preferences;
        this.refreshTokens = refreshTokens;
        this.urls = urls;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.auditService = auditService;
        this.properties = properties;
        this.clock = clock;
    }

    public UserResponse toResponse(User user) {
        UserPreferences prefs = preferences.findById(user.getId()).orElse(null);
        PreferencesResponse prefsResponse = prefs == null
                ? new PreferencesResponse("system", null, properties.shortCode().defaultLength())
                : new PreferencesResponse(prefs.getTheme(), prefs.getDefaultExpiryDays(), prefs.getShortCodeLength());
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole().name(),
                user.getCreatedAt(), prefsResponse);
    }

    @Transactional(readOnly = true)
    public UserResponse me(AuthUser authUser) {
        return toResponse(load(authUser));
    }

    @Transactional
    public UserResponse updateProfile(AuthUser authUser, UpdateProfileRequest request) {
        User user = load(authUser);
        user.setName(request.name().strip());
        String email = AuthService.normalizeEmail(request.email());
        if (!email.equals(user.getEmail())) {
            if (request.currentPassword() == null
                    || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
                throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Enter your current password to change your email");
            }
            if (users.existsByEmail(email)) {
                throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "An account with this email already exists");
            }
            user.setEmail(email);
            auditService.record(user.getId(), "EMAIL_CHANGED", "USER", user.getId(), null);
        }
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "An account with this email already exists");
        }
        return toResponse(user);
    }

    @Transactional
    public PreferencesResponse updatePreferences(AuthUser authUser, UpdatePreferencesRequest request) {
        UserPreferences prefs = preferences.findById(authUser.id())
                .orElseGet(() -> new UserPreferences(authUser.id(), (short) properties.shortCode().defaultLength()));
        prefs.setTheme(request.theme());
        prefs.setDefaultExpiryDays(request.defaultExpiryDays());
        int length = Math.max(properties.shortCode().minLength(),
                Math.min(properties.shortCode().maxLength(), request.shortCodeLength()));
        prefs.setShortCodeLength((short) length);
        preferences.save(prefs);
        return new PreferencesResponse(prefs.getTheme(), prefs.getDefaultExpiryDays(), prefs.getShortCodeLength());
    }

    /** Changes the password and signs out every other session. */
    @Transactional
    public void changePassword(AuthUser authUser, ChangePasswordRequest request) {
        AuthService.checkBcryptLength(request.newPassword());
        User user = load(authUser);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Your current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The new password must differ from the current one");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        tokenService.revokeOthers(user.getId(), authUser.sessionId(), RefreshToken.REASON_PASSWORD);
        auditService.record(user.getId(), "PASSWORD_CHANGED", "USER", user.getId(), null);
        log.info("Password changed for user {}", user.getId());
    }

    @Transactional(readOnly = true)
    public List<SessionResponse> sessions(AuthUser authUser) {
        return refreshTokens.findActiveSessions(authUser.id(), clock.instant()).stream()
                .map(t -> new SessionResponse(t.getFamilyId(), t.getDeviceLabel(), t.getSessionStartedAt(),
                        t.getCreatedAt(), t.getExpiresAt(), t.isRememberMe(),
                        t.getFamilyId().equals(authUser.sessionId())))
                .toList();
    }

    @Transactional
    public void revokeSession(AuthUser authUser, UUID sessionId) {
        boolean owned = refreshTokens.findActiveSessions(authUser.id(), clock.instant()).stream()
                .anyMatch(t -> t.getFamilyId().equals(sessionId));
        if (!owned) {
            throw new ResourceNotFoundException("Session not found");
        }
        tokenService.revokeFamily(sessionId, RefreshToken.REASON_REVOKED);
    }

    /**
     * Notifications are derived from live data on request (links expiring
     * within 3 days, links that expired in the last 7 days); nothing is stored.
     */
    @Transactional(readOnly = true)
    public List<NotificationResponse> notifications(AuthUser authUser) {
        Instant now = clock.instant();
        List<NotificationResponse> result = new ArrayList<>();
        for (Url url : urls.findExpiringBetween(authUser.id(), now, now.plus(Duration.ofDays(3)))) {
            result.add(new NotificationResponse("expiring-" + url.getId() + "-" + url.getExpiresAt().getEpochSecond(),
                    "EXPIRING_SOON", "Link expiring soon",
                    "/" + url.getShortCode() + " expires " + humanize(Duration.between(now, url.getExpiresAt())),
                    url.getId(), url.getExpiresAt()));
        }
        for (Url url : urls.findRecentlyExpired(authUser.id(), now.minus(Duration.ofDays(7)), now)) {
            result.add(new NotificationResponse("expired-" + url.getId() + "-" + url.getExpiresAt().getEpochSecond(),
                    "EXPIRED", "Link expired",
                    "/" + url.getShortCode() + " stopped redirecting and now returns 410 Gone",
                    url.getId(), url.getExpiresAt()));
        }
        result.sort((a, b) -> b.occurredAt().compareTo(a.occurredAt()));
        return result;
    }

    private static String humanize(Duration d) {
        if (d.toHours() < 1) {
            return "in " + Math.max(1, d.toMinutes()) + " minutes";
        }
        if (d.toDays() < 1) {
            return "in " + d.toHours() + " hours";
        }
        return "in " + d.toDays() + " day" + (d.toDays() == 1 ? "" : "s");
    }

    private User load(AuthUser authUser) {
        User user = users.findById(authUser.id())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Account no longer exists"));
        if (!Objects.equals(user.isEnabled(), true)) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED, "This account has been disabled");
        }
        return user;
    }
}
