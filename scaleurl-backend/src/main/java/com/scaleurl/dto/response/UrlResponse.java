package com.scaleurl.dto.response;

import java.time.Instant;
import java.util.UUID;

public record UrlResponse(
        UUID id,
        String shortCode,
        String shortUrl,
        String originalUrl,
        String title,
        boolean customAlias,
        String status,
        boolean active,
        Instant expiresAt,
        long clickCount,
        Instant lastClickedAt,
        Instant createdAt,
        Instant updatedAt) {
}
