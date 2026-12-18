package com.scaleurl.scheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.scaleurl.config.AppProperties;
import com.scaleurl.repository.PasswordResetTokenRepository;
import com.scaleurl.repository.RefreshTokenRepository;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.service.CacheService;

/**
 * Periodic housekeeping:
 * <ol>
 *   <li>Evicts cache entries of links that expired since the last run (entries
 *       already carry a TTL capped at expiry; this is a safety net).</li>
 *   <li>Deletes expired/revoked refresh tokens and expired reset tokens.</li>
 *   <li>Only if {@code app.cleanup.purge-expired-after-days > 0}: deletes links
 *       expired longer than that, together with their click history. Off by
 *       default so expired links keep their analytics.</li>
 * </ol>
 * A Redis lock makes sure only one instance runs a given cycle.
 */
@Component
public class ExpiredUrlCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExpiredUrlCleanupScheduler.class);

    private final UrlRepository urls;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final CacheService cacheService;
    private final StringRedisTemplate redis;
    private final TransactionTemplate transactions;
    private final AppProperties properties;
    private final Clock clock;
    private Instant lastRun;

    public ExpiredUrlCleanupScheduler(UrlRepository urls, RefreshTokenRepository refreshTokens,
                                      PasswordResetTokenRepository resetTokens, CacheService cacheService,
                                      StringRedisTemplate redis, TransactionTemplate transactions,
                                      AppProperties properties, Clock clock) {
        this.urls = urls;
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.cacheService = cacheService;
        this.redis = redis;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
        this.lastRun = clock.instant().minus(Duration.ofDays(1));
    }

    @Scheduled(cron = "${app.cleanup.cron}")
    public void run() {
        if (!acquireLock()) {
            log.debug("Cleanup skipped: another instance holds the lock");
            return;
        }
        Instant now = clock.instant();
        try {
            List<String> expiredCodes = urls.findShortCodesExpiredBetween(lastRun, now);
            expiredCodes.forEach(cacheService::evict);

            Integer[] removed = transactions.execute(status -> new Integer[]{
                    refreshTokens.deleteStale(now.minus(Duration.ofDays(7))),
                    resetTokens.deleteExpired(now.minus(Duration.ofDays(1)))});

            int purged = purgeLongExpired(now);
            log.info("Cleanup: evicted {} newly expired link(s) from cache, removed {} stale refresh token(s), "
                            + "{} reset token(s), purged {} link(s)",
                    expiredCodes.size(), removed == null ? 0 : removed[0], removed == null ? 0 : removed[1], purged);
            lastRun = now;
        } catch (RuntimeException e) {
            log.error("Cleanup run failed", e);
        }
    }

    private int purgeLongExpired(Instant now) {
        int days = properties.cleanup().purgeExpiredAfterDays();
        if (days <= 0) {
            return 0;
        }
        Instant cutoff = now.minus(Duration.ofDays(days));
        List<String> codes = urls.findShortCodesExpiredBefore(cutoff);
        Integer deleted = transactions.execute(status -> {
            var links = codes.stream().map(urls::findByShortCode).flatMap(java.util.Optional::stream).toList();
            urls.deleteAll(links);
            return links.size();
        });
        codes.forEach(cacheService::evict);
        return deleted == null ? 0 : deleted;
    }

    private boolean acquireLock() {
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(
                    properties.cache().keyPrefix() + ":lock:cleanup", "1", Duration.ofMinutes(2));
            return Boolean.TRUE.equals(acquired);
        } catch (RuntimeException e) {
            // Redis down: run anyway. Every step is idempotent, so concurrent runs are harmless.
            return true;
        }
    }
}
