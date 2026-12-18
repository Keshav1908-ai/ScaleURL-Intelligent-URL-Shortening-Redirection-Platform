package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;

import com.scaleurl.dto.response.PublicResponses.PlatformStats;
import com.scaleurl.repository.AnalyticsQueryRepository;
import com.scaleurl.repository.AnalyticsQueryRepository.Scope;
import com.scaleurl.repository.UrlJdbcRepository;
import com.scaleurl.repository.UserRepository;

/**
 * Real platform totals for the public landing page, memoised for one minute
 * so anonymous traffic cannot turn into aggregate queries on every request.
 */
@Service
public class PublicStatsService {

    private static final Duration TTL = Duration.ofSeconds(60);

    private final UrlJdbcRepository urlJdbc;
    private final UserRepository users;
    private final AnalyticsQueryRepository analytics;
    private final Clock clock;
    private volatile PlatformStats cached;
    private volatile Instant cachedAt = Instant.EPOCH;

    public PublicStatsService(UrlJdbcRepository urlJdbc, UserRepository users, AnalyticsQueryRepository analytics,
                              Clock clock) {
        this.urlJdbc = urlJdbc;
        this.users = users;
        this.analytics = analytics;
        this.clock = clock;
    }

    public PlatformStats stats() {
        Instant now = clock.instant();
        PlatformStats snapshot = cached;
        if (snapshot != null && cachedAt.plus(TTL).isAfter(now)) {
            return snapshot;
        }
        var counts = urlJdbc.countByStatus(null, now);
        long last24h = analytics.totals(Scope.platform(), now.minus(Duration.ofHours(24)), now.plusMillis(1)).clicks();
        snapshot = new PlatformStats(counts.total(), counts.clicks(), users.count(), last24h);
        cached = snapshot;
        cachedAt = now;
        return snapshot;
    }
}
