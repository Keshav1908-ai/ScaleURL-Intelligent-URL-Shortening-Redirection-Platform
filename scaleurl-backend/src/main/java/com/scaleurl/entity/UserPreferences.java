package com.scaleurl.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_preferences")
public class UserPreferences {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false, length = 10)
    private String theme = "system";

    @Column(name = "default_expiry_days")
    private Integer defaultExpiryDays;

    @Column(name = "short_code_length", nullable = false)
    private short shortCodeLength = 7;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserPreferences() {
    }

    public UserPreferences(UUID userId, short shortCodeLength) {
        this.userId = userId;
        this.shortCodeLength = shortCodeLength;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public UUID getUserId() { return userId; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public Integer getDefaultExpiryDays() { return defaultExpiryDays; }
    public void setDefaultExpiryDays(Integer defaultExpiryDays) { this.defaultExpiryDays = defaultExpiryDays; }
    public short getShortCodeLength() { return shortCodeLength; }
    public void setShortCodeLength(short shortCodeLength) { this.shortCodeLength = shortCodeLength; }
    public Instant getUpdatedAt() { return updatedAt; }
}
