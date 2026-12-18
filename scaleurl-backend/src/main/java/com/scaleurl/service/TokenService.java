package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.RefreshToken;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.RefreshTokenRepository;
import com.scaleurl.util.Hashing;
import com.scaleurl.util.Uuids;

/**
 * Opaque refresh tokens with rotation and reuse detection.
 *
 * <ul>
 *   <li>Only a SHA-256 hash is stored; a database leak does not leak usable tokens.</li>
 *   <li>Each refresh revokes the presented token (compare-and-set) and issues a new one in the same family.</li>
 *   <li>Presenting an already-rotated token outside a short grace window means it was
 *       copied: the whole family (session) is revoked.</li>
 * </ul>
 */
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    public record IssuedToken(String rawToken, RefreshToken token) {
    }

    private final RefreshTokenRepository repository;
    private final AuditService auditService;
    private final AppProperties.Jwt config;
    private final Clock clock;

    public TokenService(RefreshTokenRepository repository, AuditService auditService, AppProperties properties,
                        Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.config = properties.jwt();
        this.clock = clock;
    }

    @Transactional
    public IssuedToken startSession(UUID userId, String deviceLabel, boolean rememberMe) {
        Instant now = clock.instant();
        return issue(userId, Uuids.v7(), deviceLabel, rememberMe, now, now);
    }

    private IssuedToken issue(UUID userId, UUID familyId, String deviceLabel, boolean rememberMe,
                              Instant sessionStartedAt, Instant now) {
        String raw = Hashing.randomToken(32);
        Duration ttl = rememberMe ? config.refreshTokenTtl() : config.sessionRefreshTokenTtl();
        RefreshToken token = new RefreshToken(Uuids.v7(), userId, familyId, Hashing.sha256Hex(raw),
                deviceLabel, rememberMe, sessionStartedAt, now, now.plus(ttl));
        repository.save(token);
        return new IssuedToken(raw, token);
    }

    /**
     * Validates and rotates a refresh token.
     *
     * <p>{@code noRollbackFor} matters: when reuse is detected the family is
     * revoked <em>and</em> an exception is thrown; that revocation must commit.
     */
    @Transactional(noRollbackFor = ApiException.class, propagation = Propagation.REQUIRED)
    public IssuedToken rotate(String rawToken) {
        Instant now = clock.instant();
        RefreshToken token = repository.findByTokenHash(Hashing.sha256Hex(rawToken))
                .orElseThrow(TokenService::sessionExpired);

        if (token.getRevokedAt() != null) {
            boolean recentRotation = RefreshToken.REASON_ROTATED.equals(token.getRevokeReason())
                    && token.getRevokedAt().plus(config.rotationGracePeriod()).isAfter(now);
            if (recentRotation) {
                // Two tabs refreshed simultaneously; the winner already holds the new token.
                throw new ApiException(ErrorCode.TOKEN_ROTATED, "Session was refreshed by another request");
            }
            if (RefreshToken.REASON_ROTATED.equals(token.getRevokeReason())) {
                int revoked = repository.revokeFamily(token.getFamilyId(), now, RefreshToken.REASON_REUSE);
                log.warn("Refresh token reuse detected for user={}; revoked {} token(s) in session", token.getUserId(),
                        revoked);
                auditService.record(token.getUserId(), "REFRESH_TOKEN_REUSE", "SESSION", token.getFamilyId(),
                        "Session revoked after a rotated refresh token was presented again");
            }
            throw sessionExpired();
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw sessionExpired();
        }
        if (repository.revokeIfActive(token.getId(), now, RefreshToken.REASON_ROTATED) != 1) {
            throw new ApiException(ErrorCode.TOKEN_ROTATED, "Session was refreshed by another request");
        }
        return issue(token.getUserId(), token.getFamilyId(), token.getDeviceLabel(), token.isRememberMe(),
                token.getSessionStartedAt(), now);
    }

    @Transactional
    public void endSession(String rawToken) {
        repository.findByTokenHash(Hashing.sha256Hex(rawToken))
                .ifPresent(t -> repository.revokeFamily(t.getFamilyId(), clock.instant(), RefreshToken.REASON_LOGOUT));
    }

    @Transactional
    public void revokeFamily(UUID familyId, String reason) {
        repository.revokeFamily(familyId, clock.instant(), reason);
    }

    @Transactional
    public void revokeAll(UUID userId, String reason) {
        repository.revokeAllForUser(userId, clock.instant(), reason);
    }

    @Transactional
    public void revokeOthers(UUID userId, UUID keepFamily, String reason) {
        repository.revokeOtherSessions(userId, keepFamily, clock.instant(), reason);
    }

    private static ApiException sessionExpired() {
        return new ApiException(ErrorCode.SESSION_EXPIRED, "Your session has expired. Please sign in again.");
    }
}
