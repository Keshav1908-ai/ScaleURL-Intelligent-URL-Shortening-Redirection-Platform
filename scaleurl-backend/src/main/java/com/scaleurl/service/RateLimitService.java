package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import com.scaleurl.config.AppProperties;
import com.scaleurl.util.Hashing;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Distributed rate limiting backed by Redis, so limits hold across any number
 * of application instances.
 *
 * <p>Algorithm: sliding-window counter. The estimate is
 * {@code previousWindowCount × (remaining fraction of the window) + currentWindowCount},
 * which removes the 2× burst a fixed window allows at window boundaries while
 * using just two small counters per client. The check-and-increment runs as a
 * single Lua script, so concurrent requests cannot both squeeze past the limit.
 *
 * <p>If Redis is unreachable the limiter fails open (requests are allowed and
 * the failure is logged/counted): availability of redirects wins over abuse
 * protection during an outage.
 */
@Service
public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    public record Decision(boolean allowed, boolean enforced, int limit, int remaining, long resetSeconds,
                           long retryAfterSeconds, String policy) {

        static Decision unenforced(String policy) {
            return new Decision(true, false, 0, 0, 0, 0, policy);
        }
    }

    private final StringRedisTemplate redis;
    private final RedisScript<List> script;
    private final AppProperties.RateLimit config;
    private final String prefix;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final RedisAvailability availability;
    private static final long FAIL_OPEN_WARNING_INTERVAL_MS = 30_000;
    private final AtomicLong lastFailOpenWarning = new AtomicLong(Long.MIN_VALUE / 2);

    public RateLimitService(StringRedisTemplate redis, RedisScript<List> rateLimitScript, AppProperties properties,
                            Clock clock, MeterRegistry meterRegistry, RedisAvailability availability) {
        this.redis = redis;
        this.availability = availability;
        this.script = rateLimitScript;
        this.config = properties.rateLimit();
        this.prefix = properties.cache().keyPrefix();
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    /**
     * @param policyName name from {@code app.rate-limit.policies}
     * @param subject    "u:{userId}" or "ip:{address}"; IPs are hashed before use as a key
     */
    public Decision check(String policyName, String subject) {
        AppProperties.RateLimit.Policy policy = config.policies().get(policyName);
        if (!config.enabled() || policy == null) {
            return Decision.unenforced(policyName);
        }
        long windowMillis = policy.window().toMillis();
        long now = clock.millis();
        long windowIndex = now / windowMillis;
        long elapsed = now % windowMillis;
        String subjectKey = subject.startsWith("ip:") ? "ip:" + Hashing.sha256Hex(subject).substring(0, 24) : subject;
        String base = prefix + ":rl:" + policyName + ":" + subjectKey + ":";

        if (!availability.isAvailable()) {
            return failOpen(policyName, null);
        }
        List<?> result;
        try {
            result = redis.execute(script, List.of(base + windowIndex, base + (windowIndex - 1)),
                    String.valueOf(policy.limit()), String.valueOf(windowMillis), String.valueOf(elapsed));
        } catch (RuntimeException e) {
            return failOpen(policyName, e);
        }

        boolean allowed = ((Number) result.get(0)).longValue() == 1;
        long current = ((Number) result.get(1)).longValue();
        long previous = ((Number) result.get(2)).longValue();
        double weight = (double) (windowMillis - elapsed) / windowMillis;
        double estimated = previous * weight + current;
        int remaining = (int) Math.max(0, Math.floor(policy.limit() - estimated));
        long resetSeconds = Math.max(1, (windowMillis - elapsed + 999) / 1000);
        long retryAfter = allowed ? 0 : retryAfterSeconds(policy.limit(), windowMillis, elapsed, current, previous);

        meterRegistry.counter("scaleurl.ratelimit.decisions", "policy", policyName,
                "result", allowed ? "allowed" : "blocked").increment();
        if (!allowed) {
            recordViolation(policyName);
            log.info("Rate limit exceeded policy={} subjectType={}", policyName,
                    subject.startsWith("u:") ? "user" : "ip");
        }
        return new Decision(allowed, true, policy.limit(), remaining, resetSeconds, retryAfter, policyName);
    }

    private Decision failOpen(String policyName, RuntimeException e) {
        if (e != null) {
            availability.recordFailure("rate-limit", e);
        }
        // At most one warning every 30 s: under load a per-request (or per-N) warning floods the log.
        long now = clock.millis();
        long last = lastFailOpenWarning.get();
        if (now - last >= FAIL_OPEN_WARNING_INTERVAL_MS && lastFailOpenWarning.compareAndSet(last, now)) {
            log.warn("Rate limiter unavailable; allowing requests (fail-open) until Redis recovers");
        }
        meterRegistry.counter("scaleurl.ratelimit.decisions", "policy", policyName, "result", "fail_open").increment();
        return Decision.unenforced(policyName);
    }

    /** Seconds until the weighted estimate drops enough for one more request. */
    static long retryAfterSeconds(int limit, long windowMillis, long elapsed, long current, long previous) {
        if (current + 1 > limit) {
            // Must wait for the next window; then the current count becomes "previous" and decays.
            long untilNextWindow = windowMillis - elapsed;
            double neededWeight = previous == 0 && current == 0 ? 1 : (double) (limit - 1) / Math.max(1, current);
            long decay = (long) Math.ceil(windowMillis * Math.max(0, 1 - neededWeight));
            return Math.max(1, (untilNextWindow + decay + 999) / 1000);
        }
        // previous * (W - e') / W + current + 1 <= limit  =>  e' >= W * (1 - (limit - current - 1) / previous)
        double target = windowMillis * (1 - (double) (limit - current - 1) / Math.max(1, previous));
        long waitMillis = (long) Math.ceil(Math.max(0, target - elapsed));
        return Math.max(1, (waitMillis + 999) / 1000);
    }

    private void recordViolation(String policyName) {
        if (!availability.isAvailable()) {
            return;
        }
        try {
            String key = prefix + ":rl:stats:" + LocalDate.now(clock.withZone(ZoneOffset.UTC)).format(DAY);
            redis.opsForHash().increment(key, policyName, 1);
            redis.expire(key, Duration.ofDays(8));
        } catch (RuntimeException e) {
            log.debug("Could not record rate-limit statistics: {}", e.getMessage());
        }
    }

    /** Blocked-request counts per policy and day (UTC) for the last {@code days} days, shared across instances. */
    public Map<String, Map<String, Long>> violationsByDay(int days) {
        Map<String, Map<String, Long>> result = new LinkedHashMap<>();
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        for (int i = days - 1; i >= 0; i--) {
            String day = today.minusDays(i).format(DAY);
            Map<String, Long> counts = new LinkedHashMap<>();
            try {
                redis.opsForHash().entries(prefix + ":rl:stats:" + day)
                        .forEach((k, v) -> counts.put((String) k, Long.parseLong((String) v)));
            } catch (RuntimeException e) {
                log.debug("Could not read rate-limit statistics: {}", e.getMessage());
            }
            result.put(today.minusDays(i).toString(), counts);
        }
        return result;
    }

    public Map<String, AppProperties.RateLimit.Policy> policies() {
        return config.policies();
    }
}
