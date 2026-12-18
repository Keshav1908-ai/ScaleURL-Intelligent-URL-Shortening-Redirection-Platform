package com.scaleurl.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SystemSettingsRepository {

    private final JdbcTemplate jdbc;

    public SystemSettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> find(String key) {
        List<String> values = jdbc.queryForList(
                "SELECT setting_value FROM system_settings WHERE setting_key = ?", String.class, key);
        return values.stream().findFirst();
    }
}
