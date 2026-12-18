package com.scaleurl.config;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis health via PING. Replaces Spring Boot's default indicator, which parses
 * INFO output with java.util.Properties and fails on Windows Redis builds
 * whose INFO contains paths such as "C:\Users\...".
 *
 * <p>Redis being down is reported as DEGRADED rather than DOWN: redirects and
 * the API keep working from PostgreSQL, so the instance should stay in rotation.
 */
@Component("redis")
public class RedisHealthIndicator implements HealthIndicator {

    public static final Status DEGRADED = new Status("DEGRADED", "Redis unavailable; serving from PostgreSQL");

    private final StringRedisTemplate redis;

    public RedisHealthIndicator(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Health health() {
        long start = System.nanoTime();
        try {
            String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
            return Health.up()
                    .withDetail("ping", pong)
                    .withDetail("latencyMs", (System.nanoTime() - start) / 1_000_000)
                    .build();
        } catch (RuntimeException e) {
            return Health.status(DEGRADED).withDetail("error", e.getClass().getSimpleName()).build();
        }
    }
}
