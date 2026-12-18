package com.scaleurl.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Aggregation queries over click_events. All dynamic SQL fragments come from
 * enums/whitelists, never from request input; values are always bound.
 */
@Repository
public class AnalyticsQueryRepository {

    /** Which clicks a query covers. Exactly one of userId/urlId, or neither for platform-wide. */
    public record Scope(UUID userId, UUID urlId) {
        public static Scope platform() {
            return new Scope(null, null);
        }

        public static Scope user(UUID userId) {
            return new Scope(userId, null);
        }

        public static Scope url(UUID urlId) {
            return new Scope(null, urlId);
        }

        String clickPredicate() {
            if (urlId != null) {
                return "c.url_id = CAST(:urlId AS uuid)";
            }
            if (userId != null) {
                return "c.url_id IN (SELECT id FROM urls WHERE user_id = CAST(:userId AS uuid))";
            }
            return "TRUE";
        }

        void bind(MapSqlParameterSource params) {
            params.addValue("urlId", urlId == null ? null : urlId.toString());
            params.addValue("userId", userId == null ? null : userId.toString());
        }
    }

    public enum Granularity {
        HOUR("hour"), DAY("day"), WEEK("week"), MONTH("month");

        private final String sql;

        Granularity(String sql) {
            this.sql = sql;
        }
    }

    public enum Dimension {
        DEVICE("device_type", "Unknown"),
        BROWSER("browser", "Unknown"),
        OPERATING_SYSTEM("operating_system", "Unknown"),
        COUNTRY("country", "Unknown"),
        REFERRER("referrer", "Direct");

        private final String column;
        private final String nullLabel;

        Dimension(String column, String nullLabel) {
            this.column = column;
            this.nullLabel = nullLabel;
        }
    }

    public record Totals(long clicks, long uniqueVisitors) {
    }

    public record SeriesPoint(LocalDateTime bucket, long clicks, long uniqueVisitors) {
    }

    public record BreakdownRow(String label, long clicks, long uniqueVisitors) {
    }

    public record TopLinkRow(UUID id, String shortCode, String title, String originalUrl, boolean active,
                             Instant expiresAt, Instant createdAt, long totalClicks, long rangeClicks) {
    }

    public record RecentClickRow(Instant clickedAt, UUID urlId, String shortCode, String title, String country,
                                 String deviceType, String browser, String operatingSystem, String referrer) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static MapSqlParameterSource params(Scope scope, Instant from, Instant to) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to));
        scope.bind(params);
        return params;
    }

    private static final String RANGE =
            " AND c.clicked_at >= CAST(:from AS timestamptz) AND c.clicked_at < CAST(:to AS timestamptz)";

    public Totals totals(Scope scope, Instant from, Instant to) {
        return jdbc.queryForObject(
                "SELECT count(*) AS clicks, count(DISTINCT c.visitor_hash) AS visitors FROM click_events c WHERE "
                        + scope.clickPredicate() + RANGE,
                params(scope, from, to),
                (rs, i) -> new Totals(rs.getLong("clicks"), rs.getLong("visitors")));
    }

    /**
     * Gap-filled time series: every bucket between from and to is present,
     * with zero counts where there were no clicks. Buckets are computed in
     * the caller's time zone so "today" matches the user's calendar.
     */
    public List<SeriesPoint> series(Scope scope, Instant from, Instant to, Granularity granularity, String timeZone) {
        MapSqlParameterSource params = params(scope, from, to).addValue("tz", timeZone);
        String g = granularity.sql;
        String sql = """
                WITH bounds AS (
                    SELECT date_trunc('%1$s', CAST(:from AS timestamptz) AT TIME ZONE CAST(:tz AS text)) AS first_bucket,
                           date_trunc('%1$s', (CAST(:to AS timestamptz) - interval '1 microsecond') AT TIME ZONE CAST(:tz AS text)) AS last_bucket
                ),
                buckets AS (
                    SELECT generate_series(b.first_bucket, b.last_bucket, interval '1 %1$s') AS bucket FROM bounds b
                ),
                counts AS (
                    SELECT date_trunc('%1$s', c.clicked_at AT TIME ZONE CAST(:tz AS text)) AS bucket,
                           count(*) AS clicks,
                           count(DISTINCT c.visitor_hash) AS visitors
                    FROM click_events c
                    WHERE %2$s %3$s
                    GROUP BY 1
                )
                SELECT b.bucket, COALESCE(k.clicks, 0) AS clicks, COALESCE(k.visitors, 0) AS visitors
                FROM buckets b LEFT JOIN counts k ON k.bucket = b.bucket
                ORDER BY b.bucket
                """.formatted(g, scope.clickPredicate(), RANGE);
        return jdbc.query(sql, params, (rs, i) -> new SeriesPoint(
                rs.getObject("bucket", LocalDateTime.class), rs.getLong("clicks"), rs.getLong("visitors")));
    }

    public List<BreakdownRow> breakdown(Scope scope, Instant from, Instant to, Dimension dimension, int limit) {
        MapSqlParameterSource params = params(scope, from, to)
                .addValue("limit", limit)
                .addValue("nullLabel", dimension.nullLabel);
        String sql = """
                SELECT COALESCE(c.%1$s, CAST(:nullLabel AS text)) AS label,
                       count(*) AS clicks,
                       count(DISTINCT c.visitor_hash) AS visitors
                FROM click_events c
                WHERE %2$s %3$s
                GROUP BY 1
                ORDER BY clicks DESC, label ASC
                LIMIT :limit
                """.formatted(dimension.column, scope.clickPredicate(), RANGE);
        return jdbc.query(sql, params, (rs, i) -> new BreakdownRow(
                rs.getString("label"), rs.getLong("clicks"), rs.getLong("visitors")));
    }

    /** Links ranked by clicks inside the range; {@code userId == null} ranks all links. */
    public List<TopLinkRow> topLinks(UUID userId, Instant from, Instant to, int limit) {
        Scope scope = userId == null ? Scope.platform() : Scope.user(userId);
        MapSqlParameterSource params = params(scope, from, to).addValue("limit", limit);
        String linkFilter = userId == null ? "TRUE" : "u.user_id = CAST(:userId AS uuid)";
        String sql = """
                SELECT u.id, u.short_code, u.title, u.original_url, u.is_active, u.expires_at, u.created_at,
                       u.click_count, COALESCE(r.clicks, 0) AS range_clicks
                FROM urls u
                LEFT JOIN (
                    SELECT c.url_id, count(*) AS clicks
                    FROM click_events c
                    WHERE %1$s %2$s
                    GROUP BY c.url_id
                ) r ON r.url_id = u.id
                WHERE %3$s
                ORDER BY range_clicks DESC, u.click_count DESC, u.created_at DESC
                LIMIT :limit
                """.formatted(scope.clickPredicate(), RANGE, linkFilter);
        return jdbc.query(sql, params, (rs, i) -> new TopLinkRow(
                rs.getObject("id", UUID.class),
                rs.getString("short_code"),
                rs.getString("title"),
                rs.getString("original_url"),
                rs.getBoolean("is_active"),
                toInstant(rs.getTimestamp("expires_at")),
                toInstant(rs.getTimestamp("created_at")),
                rs.getLong("click_count"),
                rs.getLong("range_clicks")));
    }

    public List<RecentClickRow> recentClicks(Scope scope, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("limit", limit);
        scope.bind(params);
        String sql = """
                SELECT c.clicked_at, c.country, c.device_type, c.browser, c.operating_system, c.referrer,
                       u.id AS url_id, u.short_code, u.title
                FROM click_events c
                JOIN urls u ON u.id = c.url_id
                WHERE %s
                ORDER BY c.clicked_at DESC
                LIMIT :limit
                """.formatted(scope.clickPredicate());
        return jdbc.query(sql, params, (rs, i) -> new RecentClickRow(
                toInstant(rs.getTimestamp("clicked_at")),
                rs.getObject("url_id", UUID.class),
                rs.getString("short_code"),
                rs.getString("title"),
                rs.getString("country"),
                rs.getString("device_type"),
                rs.getString("browser"),
                rs.getString("operating_system"),
                rs.getString("referrer")));
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
