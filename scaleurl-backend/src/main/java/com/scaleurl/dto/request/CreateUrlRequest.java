package com.scaleurl.dto.request;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Detailed URL, alias and expiry rules are enforced by the service layer so
 * the same rules apply to every entry point; these annotations are a first,
 * cheap line of defence.
 */
public record CreateUrlRequest(
        @NotBlank(message = "A destination URL is required")
        @Size(max = 4096, message = "URL is too long")
        String originalUrl,
        @Size(max = 64, message = "Alias is too long")
        String customAlias,
        @Size(max = 200, message = "Title can be at most 200 characters")
        String title,
        Instant expiresAt) {
}
