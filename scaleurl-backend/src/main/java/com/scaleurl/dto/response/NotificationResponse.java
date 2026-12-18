package com.scaleurl.dto.response;

import java.time.Instant;
import java.util.UUID;

/** Derived from live link data (expiring soon, recently expired); nothing is stored. */
public record NotificationResponse(String id, String type, String title, String message, UUID linkId,
                                   Instant occurredAt) {
}
