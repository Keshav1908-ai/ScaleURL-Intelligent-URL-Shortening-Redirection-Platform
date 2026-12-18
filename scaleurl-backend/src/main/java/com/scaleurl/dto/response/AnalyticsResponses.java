package com.scaleurl.dto.response;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Response shapes for the analytics endpoints. */
public final class AnalyticsResponses {

    private AnalyticsResponses() {
    }

    public record Range(Instant from, Instant to, String timeZone, String granularity) {
    }

    /** A metric for the selected period alongside the same-length period before it. */
    public record Trend(long current, long previous, Double changePercent) {
        public static Trend of(long current, long previous) {
            Double change = previous == 0 ? null : ((current - previous) * 100.0) / previous;
            return new Trend(current, previous, change);
        }
    }

    public record Overview(
            Range range,
            long totalLinks,
            long activeLinks,
            long expiredLinks,
            long disabledLinks,
            long totalClicks,
            Trend clicks,
            Trend uniqueVisitors,
            Trend linksCreated,
            long todayClicks,
            double averageDailyClicks) {
    }

    public record SeriesPoint(LocalDateTime bucket, long clicks, long uniqueVisitors) {
    }

    public record TimeSeries(Range range, List<SeriesPoint> points, long totalClicks) {
    }

    public record BreakdownItem(String label, long clicks, long uniqueVisitors, double share) {
    }

    public record Breakdown(Range range, String dimension, List<BreakdownItem> items, long totalClicks) {
    }

    public record TopLink(UUID id, String shortCode, String shortUrl, String title, String originalUrl,
                          String status, Instant createdAt, long totalClicks, long rangeClicks) {
    }

    public record RecentClick(Instant clickedAt, UUID linkId, String shortCode, String title, String country,
                              String deviceType, String browser, String operatingSystem, String referrer) {
    }

    public record ActivityItem(String type, Instant occurredAt, UUID linkId, String shortCode, String title,
                               String detail) {
    }

    public record LinkAnalytics(
            UrlResponse link,
            Range range,
            long clicks,
            long uniqueVisitors,
            long todayClicks,
            double averageDailyClicks,
            List<SeriesPoint> series,
            List<BreakdownItem> devices,
            List<BreakdownItem> browsers,
            List<BreakdownItem> operatingSystems,
            List<BreakdownItem> countries,
            List<BreakdownItem> referrers,
            List<RecentClick> recentClicks) {
    }
}
