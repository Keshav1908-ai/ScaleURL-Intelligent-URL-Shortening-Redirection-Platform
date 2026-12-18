package com.scaleurl.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Strongly typed view of the {@code app.*} configuration tree (see application.yml).
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String publicBaseUrl,
        String frontendUrl,
        Cors cors,
        Jwt jwt,
        ShortCode shortCode,
        Alias alias,
        UrlRules url,
        Links links,
        Guest guest,
        Cache cache,
        Analytics analytics,
        RateLimit rateLimit,
        Cleanup cleanup,
        Admin admin,
        Mail mail) {

    public record Cors(List<String> allowedOrigins) {
    }

    public record Jwt(
            String secret,
            boolean allowEphemeralSecret,
            String issuer,
            Duration accessTokenTtl,
            Duration refreshTokenTtl,
            Duration sessionRefreshTokenTtl,
            String cookieName,
            boolean cookieSecure,
            Duration rotationGracePeriod) {
    }

    public record ShortCode(int defaultLength, int minLength, int maxLength, int maxAttempts) {
    }

    public record Alias(int minLength, int maxLength, List<String> reserved) {
        public Set<String> reservedSet() {
            return reserved == null ? Set.of()
                    : reserved.stream().map(String::toLowerCase).collect(Collectors.toUnmodifiableSet());
        }
    }

    public record UrlRules(int maxLength, boolean allowPrivateHosts, List<String> blockedHosts) {
    }

    public record Links(Duration maxExpiry, Duration minExpiryLead) {
    }

    public record Guest(boolean enabled, Duration defaultExpiry, Duration maxExpiry) {
    }

    public record Cache(String keyPrefix, Duration ttl, Duration negativeTtl, Duration tombstoneTtl,
                        Duration failureBackoff) {
    }

    public record Analytics(
            String hashSecret,
            Duration dedupeWindow,
            int queueCapacity,
            Duration flushInterval,
            int batchSize,
            int writerThreads,
            boolean trustCountryHeader,
            String countryHeader,
            Duration maxRange) {

        public Analytics {
            if (writerThreads < 1) {
                writerThreads = 1;
            }
        }
    }

    public record RateLimit(boolean enabled, Map<String, Policy> policies) {
        public record Policy(int limit, Duration window) {
        }
    }

    public record Cleanup(String cron, int purgeExpiredAfterDays) {
    }

    public record Admin(String bootstrapEmail, String bootstrapPassword, String bootstrapName) {
    }

    public record Mail(boolean logResetLinks, Duration resetTokenTtl) {
    }
}
