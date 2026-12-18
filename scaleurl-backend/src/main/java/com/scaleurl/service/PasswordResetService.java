package com.scaleurl.service;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.PasswordResetToken;
import com.scaleurl.entity.RefreshToken;
import com.scaleurl.entity.User;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.PasswordResetTokenRepository;
import com.scaleurl.repository.UserRepository;
import com.scaleurl.util.Hashing;
import com.scaleurl.util.Uuids;

/**
 * Password reset with single-use, hashed, 30-minute tokens.
 *
 * <p>Delivery is delegated to {@link PasswordResetNotifier}.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AuditService auditService;
    private final PasswordResetNotifier notifier;
    private final AppProperties properties;
    private final Clock clock;

    public PasswordResetService(UserRepository users, PasswordResetTokenRepository tokens,
                                PasswordEncoder passwordEncoder, TokenService tokenService, AuditService auditService,
                                PasswordResetNotifier notifier, AppProperties properties, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.auditService = auditService;
        this.notifier = notifier;
        this.properties = properties;
        this.clock = clock;
    }

    /** Always succeeds from the caller's perspective, so account existence is not revealed. */
    @Transactional
    public void requestReset(String email) {
        users.findByEmail(AuthService.normalizeEmail(email)).filter(User::isEnabled).ifPresent(user -> {
            Instant now = clock.instant();
            tokens.invalidateAllForUser(user.getId(), now);
            String raw = Hashing.randomToken(32);
            tokens.save(new PasswordResetToken(Uuids.v7(), user.getId(), Hashing.sha256Hex(raw), now,
                    now.plus(properties.mail().resetTokenTtl())));
            notifier.send(user, properties.frontendUrl() + "/reset-password?token=" + raw);
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        AuthService.checkBcryptLength(newPassword);
        Instant now = clock.instant();
        PasswordResetToken token = tokens.findByTokenHash(Hashing.sha256Hex(rawToken))
                .orElseThrow(PasswordResetService::invalid);
        if (tokens.markUsed(token.getId(), now) != 1) {
            throw invalid();
        }
        User user = users.findById(token.getUserId()).orElseThrow(PasswordResetService::invalid);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        tokenService.revokeAll(user.getId(), RefreshToken.REASON_PASSWORD);
        auditService.record(user.getId(), "PASSWORD_RESET", "USER", user.getId(), null);
        log.info("Password reset completed for user {}", user.getId());
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.INVALID_TOKEN, "This reset link is invalid or has expired");
    }
}
