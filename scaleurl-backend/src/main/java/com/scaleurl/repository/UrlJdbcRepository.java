package com.scaleurl.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Hand-written SQL for operations where PostgreSQL semantics matter more than
 * ORM convenience.
 */
@Repository
public class UrlJdbcRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public UrlJdbcRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record NewUrl(UUID id, UUID userId, String originalUrl, String shortCode, String customAlias,
                         String title, Instant expiresAt, Instant createdAt) {
    }

    /**
     * Atomically claims {@code shortCode}. Uniqueness is decided by the
     * uk_urls_short_code / uk_urls_custom_alias constraints, so concurrent
     * requests for the same identifier cannot both succeed regardless of any
     * prior availability check. ON CONFLICT DO NOTHING (instead of catching a
     * unique violation) keeps the surrounding transaction usable for retries.
     *
     * @return true if the row was inserted, false if the identifier was already taken
     */
    public boolean insertIfAbsent(NewUrl url) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", url.id().toString())
                .addValue("userId", url.userId() == null ? null : url.userId().toString())
                .addValue("originalUrl", url.originalUrl())
                .addValue("shortCode", url.shortCode())
                .addValue("customAlias", url.customAlias())
                .addValue("title", url.title())
                .addValue("expiresAt", url.expiresAt() == null ? null : Timestamp.from(url.expiresAt()))
                .addValue("now", Timestamp.from(url.createdAt()));
        int inserted = jdbc.update("""
                INSERT INTO urls (id, user_id, original_url, short_code, custom_alias, title, is_active,
                                  expires_at, click_count, version, created_at, updated_at)
                VALUES (CAST(:id AS uuid), CAST(:userId AS uuid), :originalUrl, :shortCode,
                        CAST(:customAlias AS varchar), CAST(:title AS varchar), TRUE,
                        CAST(:expiresAt AS timestamptz), 0, 0, CAST(:now AS timestamptz), CAST(:now AS timestamptz))
                ON CONFLICT DO NOTHING
                """, params);
        return inserted == 1;
    }

    public record LinkCounts(long total, long active, long expired, long disabled, long clicks) {
    }

    /** Link counts by status in one pass. {@code userId == null} means platform-wide. */
    public LinkCounts countByStatus(UUID userId, Instant now) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId == null ? null : userId.toString())
                .addValue("now", Timestamp.from(now));
        String scope = userId == null ? "" : "WHERE user_id = CAST(:userId AS uuid)";
        return jdbc.queryForObject("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE is_active AND (expires_at IS NULL OR expires_at > CAST(:now AS timestamptz))) AS active,
                       count(*) FILTER (WHERE is_active AND expires_at <= CAST(:now AS timestamptz)) AS expired,
                       count(*) FILTER (WHERE NOT is_active) AS disabled,
                       COALESCE(sum(click_count), 0) AS clicks
                FROM urls
                """ + scope, params, (rs, i) -> new LinkCounts(
                rs.getLong("total"), rs.getLong("active"), rs.getLong("expired"),
                rs.getLong("disabled"), rs.getLong("clicks")));
    }

    public long countCreatedBetween(UUID userId, Instant from, Instant to) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId == null ? null : userId.toString())
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to));
        String scope = userId == null ? "" : " AND user_id = CAST(:userId AS uuid)";
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM urls
                WHERE created_at >= CAST(:from AS timestamptz) AND created_at < CAST(:to AS timestamptz)
                """ + scope, params, Long.class);
        return count == null ? 0 : count;
    }
}
