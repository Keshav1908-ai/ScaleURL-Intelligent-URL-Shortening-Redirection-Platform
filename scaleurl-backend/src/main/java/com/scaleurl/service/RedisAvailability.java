package com.scaleurl.service;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;

/**
 * Shared circuit breaker for Redis. After any Redis error, all Redis-backed
 * features (cache, rate limiting, click de-duplication) skip Redis for a short
 * back-off window instead of each paying a connection timeout per request.
 * After the window the next call probes Redis again.
 */
@Component
public class RedisAvailability {

    private static final Logger log = LoggerFactory.getLogger(RedisAvailability.class);

    private final Clock clock;
    private final long backoffMillis;
    private volatile long unavailableUntilMillis;

    public RedisAvailability(AppProperties properties, Clock clock) {
        this.clock = clock;
        this.backoffMillis = properties.cache().failureBackoff().toMillis();
    }

    public boolean isAvailable() {
        return clock.millis() >= unavailableUntilMillis;
    }

    public void recordFailure(String operation, RuntimeException e) {
        boolean wasAvailable = isAvailable();
        unavailableUntilMillis = clock.millis() + backoffMillis;
        if (wasAvailable) {
            log.warn("Redis {} failed ({}); using PostgreSQL-only mode for {} ms", operation,
                    e.getClass().getSimpleName(), backoffMillis);
        }
    }
}
