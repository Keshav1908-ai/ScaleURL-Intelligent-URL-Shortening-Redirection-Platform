package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.Url;
import com.scaleurl.util.AfterCommit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Redis cache of short-code → link mappings ({@code scaleurl:link:{code}}).
 *
 * <h2>Consistency</h2>
 * Every entry carries the row's optimistic-lock version. Writes go through a
 * Lua script that only replaces an entry holding an older version, so the
 * classic race (a reader loads v1 from PostgreSQL, an update commits v2 and
 * refreshes the cache, then the slow reader writes v1 back) cannot leave a
 * stale mapping behind. Updates refresh the entry after commit; deletes leave
 * a short-lived tombstone; unknown codes are negatively cached briefly.
 *
 * <h2>Availability</h2>
 * Redis is an optimisation, never the source of truth. Any Redis error is
 * treated as a cache miss, Redis is then skipped for a short back-off window
 * (so redirects do not each wait for a timeout), and invalidations that could
 * not be applied are retried once Redis is reachable again.
 */
@Service
public class CacheService {

    private static final Logger log = LoggerFactory.getLogger(CacheService.class);

    public enum State { PRESENT, MISSING, DELETED }

    public record CachedLink(State state, UUID id, String originalUrl, boolean active, Instant expiresAt,
                             long version) {

        public static CachedLink of(Url url) {
            return new CachedLink(State.PRESENT, url.getId(), url.getOriginalUrl(), url.isActive(),
                    url.getExpiresAt(), url.getVersion());
        }

        public boolean exists() {
            return state == State.PRESENT;
        }
    }

    private static final long MISSING_VERSION = -1;

    private final StringRedisTemplate redis;
    private final RedisScript<Long> writeScript;
    private final AppProperties.Cache config;
    private final Clock clock;
    private final Counter hits;
    private final Counter misses;
    private final Counter negativeHits;
    private final Counter errors;
    private final Set<String> pendingInvalidations = ConcurrentHashMap.newKeySet();
    private final RedisAvailability availability;

    public CacheService(StringRedisTemplate redis, RedisScript<Long> cacheWriteIfNewerScript,
                        AppProperties properties, Clock clock, MeterRegistry meterRegistry,
                        RedisAvailability availability) {
        this.redis = redis;
        this.availability = availability;
        this.writeScript = cacheWriteIfNewerScript;
        this.config = properties.cache();
        this.clock = clock;
        this.hits = counter(meterRegistry, "hit");
        this.misses = counter(meterRegistry, "miss");
        this.negativeHits = counter(meterRegistry, "negative_hit");
        this.errors = counter(meterRegistry, "error");
    }

    private static Counter counter(MeterRegistry registry, String result) {
        return Counter.builder("scaleurl.cache.requests")
                .description("Short-link cache lookups by result")
                .tag("result", result)
                .register(registry);
    }

    public String key(String shortCode) {
        return config.keyPrefix() + ":link:" + shortCode;
    }

    // ------------------------------------------------------------------ reads

    /** @return the cached entry (possibly a negative/tombstone marker), or empty on a miss or Redis failure. */
    public Optional<CachedLink> get(String shortCode) {
        if (!isAvailable()) {
            misses.increment();
            return Optional.empty();
        }
        try {
            Map<Object, Object> hash = redis.opsForHash().entries(key(shortCode));
            if (hash.isEmpty()) {
                misses.increment();
                return Optional.empty();
            }
            CachedLink link = decode(hash);
            if (link == null) {
                redis.delete(key(shortCode));
                misses.increment();
                return Optional.empty();
            }
            (link.exists() ? hits : negativeHits).increment();
            return Optional.of(link);
        } catch (RuntimeException e) {
            onFailure("read", e);
            misses.increment();
            return Optional.empty();
        }
    }

    // ----------------------------------------------------------------- writes

    /** Populates the cache after a database read; never overwrites newer data. */
    public void cacheIfNewer(CachedLink link, String shortCode) {
        Duration ttl = ttlFor(link.expiresAt());
        if (ttl == null) {
            return;
        }
        write(shortCode, link, ttl, false);
    }

    /** Remembers briefly that a code does not exist, shielding PostgreSQL from repeated misses. */
    public void cacheMissing(String shortCode) {
        write(shortCode, new CachedLink(State.MISSING, null, null, false, null, MISSING_VERSION),
                config.negativeTtl(), false);
    }

    /** After the creating transaction commits: replace whatever is cached (e.g. a negative marker). */
    public void putAfterCommit(Url url) {
        CachedLink link = CachedLink.of(url);
        String code = url.getShortCode();
        AfterCommit.run(() -> {
            Duration ttl = ttlFor(link.expiresAt());
            if (ttl == null) {
                evict(code);
            } else {
                write(code, link, ttl, true);
            }
        });
    }

    /** After an update commits: write the new version through (ignored if something newer is cached). */
    public void refreshAfterCommit(Url url) {
        CachedLink link = CachedLink.of(url);
        String code = url.getShortCode();
        AfterCommit.run(() -> {
            Duration ttl = ttlFor(link.expiresAt());
            if (ttl == null) {
                evict(code);
            } else {
                write(code, link, ttl, false);
            }
        });
    }

    /** After a delete commits: leave a tombstone newer than any in-flight read of the old row. */
    public void tombstoneAfterCommit(String shortCode, long deletedVersion) {
        CachedLink tombstone = new CachedLink(State.DELETED, null, null, false, null, deletedVersion + 1);
        AfterCommit.run(() -> write(shortCode, tombstone, config.tombstoneTtl(), false));
    }

    public void evict(String shortCode) {
        if (!isAvailable()) {
            pendingInvalidations.add(shortCode);
            return;
        }
        try {
            redis.delete(key(shortCode));
        } catch (RuntimeException e) {
            pendingInvalidations.add(shortCode);
            onFailure("evict", e);
        }
    }

    private void write(String shortCode, CachedLink link, Duration ttl, boolean force) {
        if (!isAvailable()) {
            if (link.state() != State.MISSING) {
                pendingInvalidations.add(shortCode);
            }
            return;
        }
        List<String> args = new ArrayList<>(16);
        args.add(Long.toString(link.version()));
        args.add(Long.toString(Math.max(1, ttl.toMillis())));
        args.addAll(encode(link));
        try {
            if (force) {
                // Creation: whatever is cached for this code (negative marker or a
                // tombstone of a previously deleted link) is obsolete.
                redis.delete(key(shortCode));
            }
            redis.execute(writeScript, List.of(key(shortCode)), args.toArray());
        } catch (RuntimeException e) {
            if (link.state() != State.MISSING) {
                pendingInvalidations.add(shortCode);
            }
            onFailure("write", e);
        }
    }

    /**
     * Retries invalidations that failed while Redis was unreachable, so a
     * mapping updated during an outage is not served stale afterwards.
     */
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void retryPendingInvalidations() {
        if (pendingInvalidations.isEmpty() || !isAvailable()) {
            return;
        }
        for (String code : List.copyOf(pendingInvalidations)) {
            try {
                redis.delete(key(code));
                pendingInvalidations.remove(code);
            } catch (RuntimeException e) {
                onFailure("retry-evict", e);
                return;
            }
        }
        log.info("Applied deferred cache invalidations after Redis recovered");
    }

    // ------------------------------------------------------------------ misc

    private Duration ttlFor(Instant expiresAt) {
        Duration ttl = config.ttl();
        if (expiresAt != null) {
            Duration untilExpiry = Duration.between(clock.instant(), expiresAt);
            if (untilExpiry.isNegative() || untilExpiry.isZero()) {
                return null;
            }
            if (untilExpiry.compareTo(ttl) < 0) {
                ttl = untilExpiry;
            }
        }
        return ttl;
    }

    public boolean isAvailable() {
        return availability.isAvailable();
    }

    private void onFailure(String operation, RuntimeException e) {
        errors.increment();
        availability.recordFailure("cache " + operation, e);
    }

    public int pendingInvalidationCount() {
        return pendingInvalidations.size();
    }

    public record Stats(long hits, long misses, long negativeHits, long errors, boolean available) {
    }

    public Stats stats() {
        return new Stats((long) hits.count(), (long) misses.count(), (long) negativeHits.count(),
                (long) errors.count(), isAvailable());
    }

    private static List<String> encode(CachedLink link) {
        List<String> fields = new ArrayList<>(12);
        fields.add("s");
        fields.add(link.state().name());
        fields.add("v");
        fields.add(Long.toString(link.version()));
        if (link.exists()) {
            fields.add("id");
            fields.add(link.id().toString());
            fields.add("u");
            fields.add(link.originalUrl());
            fields.add("a");
            fields.add(link.active() ? "1" : "0");
            fields.add("e");
            fields.add(link.expiresAt() == null ? "" : Long.toString(link.expiresAt().toEpochMilli()));
        }
        return fields;
    }

    private static CachedLink decode(Map<Object, Object> hash) {
        try {
            State state = State.valueOf((String) hash.get("s"));
            long version = Long.parseLong((String) hash.get("v"));
            if (state != State.PRESENT) {
                return new CachedLink(state, null, null, false, null, version);
            }
            String expires = (String) hash.get("e");
            return new CachedLink(state,
                    UUID.fromString((String) hash.get("id")),
                    (String) hash.get("u"),
                    "1".equals(hash.get("a")),
                    expires == null || expires.isEmpty() ? null : Instant.ofEpochMilli(Long.parseLong(expires)),
                    version);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
