package com.scaleurl.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.Role;
import com.scaleurl.entity.User;
import com.scaleurl.util.Hashing;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Issues and validates short-lived HS256 access tokens. Validation is purely
 * cryptographic (no database access), which keeps the API stateless.
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final String issuer;
    private final long accessTtlSeconds;
    private final Clock clock;

    public JwtService(AppProperties properties, Clock clock) {
        AppProperties.Jwt jwt = properties.jwt();
        this.issuer = jwt.issuer();
        this.accessTtlSeconds = jwt.accessTokenTtl().toSeconds();
        this.clock = clock;
        this.key = Keys.hmacShaKeyFor(resolveSecret(jwt));
    }

    private static byte[] resolveSecret(AppProperties.Jwt jwt) {
        if (jwt.secret() != null && !jwt.secret().isBlank()) {
            byte[] bytes = jwt.secret().getBytes(StandardCharsets.UTF_8);
            if (bytes.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes long");
            }
            return bytes;
        }
        if (jwt.allowEphemeralSecret()) {
            log.warn("JWT_SECRET is not set: using a random per-process signing key (dev only). "
                    + "Access tokens will not be valid across restarts or multiple instances.");
            return Hashing.randomBytes(64);
        }
        throw new IllegalStateException("JWT_SECRET must be configured (at least " + MIN_SECRET_BYTES + " bytes)");
    }

    public String issueAccessToken(User user, UUID sessionId) {
        Instant now = clock.instant();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .claim("sid", sessionId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessTtlSeconds)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public long accessTokenTtlSeconds() {
        return accessTtlSeconds;
    }

    /**
     * @throws TokenValidationException if the token is malformed, tampered with or expired
     */
    public AuthUser parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .clock(() -> Date.from(clock.instant()))
                    .clockSkewSeconds(30)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return new AuthUser(
                    UUID.fromString(claims.getSubject()),
                    claims.get("email", String.class),
                    Role.valueOf(claims.get("role", String.class)),
                    UUID.fromString(claims.get("sid", String.class)));
        } catch (ExpiredJwtException e) {
            throw new TokenValidationException(true);
        } catch (JwtException | IllegalArgumentException | NullPointerException e) {
            throw new TokenValidationException(false);
        }
    }

    public static class TokenValidationException extends RuntimeException {
        private final boolean expired;

        public TokenValidationException(boolean expired) {
            super(expired ? "Access token expired" : "Invalid access token");
            this.expired = expired;
        }

        public boolean isExpired() {
            return expired;
        }
    }
}
