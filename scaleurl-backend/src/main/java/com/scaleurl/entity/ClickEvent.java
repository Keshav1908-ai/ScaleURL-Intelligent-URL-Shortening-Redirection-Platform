package com.scaleurl.entity;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Read model for a recorded visit. Rows are written in batches by
 * {@link com.scaleurl.repository.ClickEventBatchWriter}, never through JPA.
 */
@Entity
@Immutable
@Table(name = "click_events")
public class ClickEvent {

    @Id
    private UUID id;

    @Column(name = "url_id", nullable = false)
    private UUID urlId;

    @Column(name = "clicked_at", nullable = false)
    private Instant clickedAt;

    @Column(length = 2)
    private String country;

    @Column(name = "device_type", nullable = false)
    private String deviceType;

    @Column(nullable = false)
    private String browser;

    @Column(name = "operating_system", nullable = false)
    private String operatingSystem;

    @Column(columnDefinition = "text")
    private String referrer;

    @Column(name = "visitor_hash", nullable = false)
    private String visitorHash;

    protected ClickEvent() {
    }

    public UUID getId() { return id; }
    public UUID getUrlId() { return urlId; }
    public Instant getClickedAt() { return clickedAt; }
    public String getCountry() { return country; }
    public String getDeviceType() { return deviceType; }
    public String getBrowser() { return browser; }
    public String getOperatingSystem() { return operatingSystem; }
    public String getReferrer() { return referrer; }
    public String getVisitorHash() { return visitorHash; }
}
