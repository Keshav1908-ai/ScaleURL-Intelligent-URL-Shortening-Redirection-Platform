package com.scaleurl.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;

/**
 * Expiration rules. All instants are UTC. For registered users a null expiry
 * means "never expires"; guest links always expire (default 7 days, max 30).
 */
@Component
public class ExpirationPolicy {

    private final AppProperties.Links links;
    private final AppProperties.Guest guest;
    private final Clock clock;

    public ExpirationPolicy(AppProperties properties, Clock clock) {
        this.links = properties.links();
        this.guest = properties.guest();
        this.clock = clock;
    }

    public Instant forCreate(Instant requested, boolean isGuest) {
        Instant now = clock.instant();
        if (requested == null) {
            return isGuest ? now.plus(guest.defaultExpiry()) : null;
        }
        validate(requested, now, isGuest);
        return requested;
    }

    /** Unchanged expiries are accepted as-is, so editing the title of an expired link still works. */
    public Instant forUpdate(Instant requested, Instant current) {
        if (requested == null || Objects.equals(requested, current)) {
            return requested;
        }
        validate(requested, clock.instant(), false);
        return requested;
    }

    private void validate(Instant requested, Instant now, boolean isGuest) {
        if (requested.isBefore(now.plus(links.minExpiryLead()))) {
            throw new ApiException(ErrorCode.INVALID_EXPIRATION, "Expiration must be at least "
                    + links.minExpiryLead().toMinutes() + " minute(s) in the future");
        }
        var max = isGuest ? guest.maxExpiry() : links.maxExpiry();
        if (requested.isAfter(now.plus(max))) {
            throw new ApiException(ErrorCode.INVALID_EXPIRATION, isGuest
                    ? "Guest links can expire at most " + max.toDays() + " days from now. Sign in for longer-lived links."
                    : "Expiration can be at most " + max.toDays() + " days in the future");
        }
    }
}
