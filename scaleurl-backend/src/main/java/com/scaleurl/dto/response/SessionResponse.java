package com.scaleurl.dto.response;

import java.time.Instant;
import java.util.UUID;

public record SessionResponse(UUID id, String device, Instant signedInAt, Instant lastActiveAt, Instant expiresAt,
                              boolean rememberMe, boolean current) {
}
