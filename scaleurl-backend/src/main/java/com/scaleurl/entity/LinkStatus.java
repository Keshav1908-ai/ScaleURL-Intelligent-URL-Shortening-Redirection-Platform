package com.scaleurl.entity;

import java.time.Instant;

/**
 * Derived link state. Precedence: a disabled link reports DISABLED even if it
 * has also passed its expiry, because re-enabling would not make it redirect.
 */
public enum LinkStatus {
    ACTIVE,
    EXPIRED,
    DISABLED;

    public static LinkStatus of(boolean active, Instant expiresAt, Instant now) {
        if (!active) {
            return DISABLED;
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            return EXPIRED;
        }
        return ACTIVE;
    }
}
