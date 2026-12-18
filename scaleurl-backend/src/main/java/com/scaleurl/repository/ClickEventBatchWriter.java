package com.scaleurl.repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists click events in JDBC batches and bumps the denormalised
 * {@code urls.click_count} with atomic {@code click_count = click_count + n}
 * increments, so concurrent writers from several instances never lose counts.
 */
@Repository
public class ClickEventBatchWriter {

    public record ClickRow(UUID id, UUID urlId, Instant clickedAt, String country, String deviceType,
                           String browser, String operatingSystem, String referrer, String visitorHash) {
    }

    private final JdbcTemplate jdbc;

    public ClickEventBatchWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void write(List<ClickRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO click_events (id, url_id, clicked_at, country, device_type, browser,
                                          operating_system, referrer, visitor_hash)
                SELECT CAST(? AS uuid), CAST(? AS uuid), CAST(? AS timestamptz), CAST(? AS varchar), CAST(? AS varchar),
                       CAST(? AS varchar), CAST(? AS varchar), CAST(? AS text), CAST(? AS varchar)
                WHERE EXISTS (SELECT 1 FROM urls WHERE id = CAST(? AS uuid))
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ClickRow row = rows.get(i);
                ps.setString(1, row.id().toString());
                ps.setString(2, row.urlId().toString());
                ps.setTimestamp(3, Timestamp.from(row.clickedAt()));
                ps.setString(4, row.country());
                ps.setString(5, row.deviceType());
                ps.setString(6, row.browser());
                ps.setString(7, row.operatingSystem());
                if (row.referrer() == null) {
                    ps.setNull(8, Types.VARCHAR);
                } else {
                    ps.setString(8, row.referrer());
                }
                ps.setString(9, row.visitorHash());
                ps.setString(10, row.urlId().toString());
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });

        // One UPDATE per link (not per click). Sorted by id so concurrent batches
        // always lock rows in the same order and cannot deadlock each other.
        Map<UUID, List<ClickRow>> byUrl = rows.stream().collect(Collectors.groupingBy(ClickRow::urlId));
        List<Map.Entry<UUID, List<ClickRow>>> entries = byUrl.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList();
        jdbc.batchUpdate("""
                UPDATE urls SET click_count = click_count + ?,
                                last_clicked_at = GREATEST(COALESCE(last_clicked_at, ?), ?)
                WHERE id = ?
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Map.Entry<UUID, List<ClickRow>> entry = entries.get(i);
                Timestamp latest = Timestamp.from(entry.getValue().stream()
                        .map(ClickRow::clickedAt).max(Comparator.naturalOrder()).orElseThrow());
                ps.setLong(1, entry.getValue().size());
                ps.setTimestamp(2, latest);
                ps.setTimestamp(3, latest);
                ps.setObject(4, entry.getKey());
            }

            @Override
            public int getBatchSize() {
                return entries.size();
            }
        });
    }
}
