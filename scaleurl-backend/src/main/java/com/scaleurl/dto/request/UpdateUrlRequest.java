package com.scaleurl.dto.request;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Full replacement of a link's editable fields (PUT semantics):
 * a null {@code expiresAt} removes the expiration, a null {@code title} clears it.
 * The short code / alias is immutable.
 */
public record UpdateUrlRequest(
        @NotBlank(message = "A destination URL is required")
        @Size(max = 4096, message = "URL is too long")
        String originalUrl,
        @Size(max = 200, message = "Title can be at most 200 characters")
        String title,
        Instant expiresAt) {
}
