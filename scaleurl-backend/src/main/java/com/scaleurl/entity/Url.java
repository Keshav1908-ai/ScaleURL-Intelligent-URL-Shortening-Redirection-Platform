package com.scaleurl.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A short link. New rows are inserted through
 * {@link com.scaleurl.repository.UrlRepository#insertIfAbsent} (INSERT ... ON CONFLICT DO NOTHING)
 * so identifier uniqueness is decided atomically by PostgreSQL; JPA is used for reads and updates.
 */
@Entity
@Table(name = "urls")
public class Url {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "original_url", nullable = false, columnDefinition = "text")
    private String originalUrl;

    @Column(name = "short_code", nullable = false, length = 64, updatable = false)
    private String shortCode;

    @Column(name = "custom_alias", length = 64, updatable = false)
    private String customAlias;

    @Column(length = 200)
    private String title;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Maintained by the click ingestion pipeline with atomic SQL increments. */
    @Column(name = "click_count", nullable = false, insertable = false, updatable = false)
    private long clickCount;

    @Column(name = "last_clicked_at", insertable = false, updatable = false)
    private Instant lastClickedAt;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Url() {
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public LinkStatus status(Instant now) {
        return LinkStatus.of(active, expiresAt, now);
    }

    public boolean isOwnedBy(UUID candidate) {
        return userId != null && userId.equals(candidate);
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getOriginalUrl() { return originalUrl; }
    public void setOriginalUrl(String originalUrl) { this.originalUrl = originalUrl; }
    public String getShortCode() { return shortCode; }
    public String getCustomAlias() { return customAlias; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public long getClickCount() { return clickCount; }
    public Instant getLastClickedAt() { return lastClickedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
