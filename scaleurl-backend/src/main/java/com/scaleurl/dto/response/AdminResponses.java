package com.scaleurl.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AdminResponses {

    private AdminResponses() {
    }

    public record Overview(
            long totalUsers,
            long newUsersToday,
            long totalLinks,
            long activeLinks,
            long expiredLinks,
            long disabledLinks,
            long linksCreatedToday,
            long totalRedirects,
            long redirectsToday,
            long redirectsLast7Days,
            long activeSessions,
            List<AnalyticsResponses.SeriesPoint> redirectSeries,
            List<AnalyticsResponses.TopLink> topLinks) {
    }

    public record AdminUser(UUID id, String name, String email, String role, boolean enabled, Instant createdAt,
                            long linkCount) {
    }

    public record AdminUrl(UrlResponse link, UUID ownerId, String ownerEmail) {
    }

    public record ComponentHealth(String status, Long latencyMs, String detail) {
    }

    public record CacheStats(long hits, long misses, long negativeHits, long errors, Double hitRatio,
                             boolean redisAvailable) {
    }

    public record RateLimitStats(Map<String, PolicyStats> policies, Map<String, Long> blockedLast7Days,
                                 long blockedToday) {
    }

    public record PolicyStats(int limit, long windowSeconds, long blockedToday) {
    }

    public record ClickPipelineStats(long queued, long recorded, long dropped, long deduplicated, long failed) {
    }

    public record JvmStats(long heapUsedBytes, long heapMaxBytes, int availableProcessors, int liveThreads,
                           long uptimeSeconds) {
    }

    public record SystemHealth(
            String status,
            Instant checkedAt,
            ComponentHealth database,
            ComponentHealth redis,
            CacheStats cache,
            RateLimitStats rateLimits,
            ClickPipelineStats clickPipeline,
            JvmStats jvm,
            Map<String, Object> http) {
    }

    public record AuditEntry(UUID id, UUID actorId, String action, String targetType, String targetId,
                             String details, Instant createdAt) {
    }
}
