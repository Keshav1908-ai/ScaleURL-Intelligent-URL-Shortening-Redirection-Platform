package com.scaleurl.exception;

import com.scaleurl.service.RateLimitService.Decision;

public class RateLimitExceededException extends ApiException {

    private final transient Decision decision;

    public RateLimitExceededException(Decision decision) {
        super(ErrorCode.RATE_LIMIT_EXCEEDED, "Too many requests. Please retry in "
                + Math.max(1, decision.retryAfterSeconds()) + " seconds.");
        this.decision = decision;
    }

    public Decision getDecision() {
        return decision;
    }
}
