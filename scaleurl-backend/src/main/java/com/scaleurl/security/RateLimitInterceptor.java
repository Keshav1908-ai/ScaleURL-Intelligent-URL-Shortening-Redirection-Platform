package com.scaleurl.security;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.scaleurl.exception.RateLimitExceededException;
import com.scaleurl.service.RateLimitService;
import com.scaleurl.service.RateLimitService.Decision;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Enforces rate limits after authentication (so per-user limits can apply)
 * but before controller code runs.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    static final String DEFAULT_API_POLICY = "api";

    private final RateLimitService rateLimitService;

    public RateLimitInterceptor(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method) || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        Optional<AuthUser> user = CurrentUser.get();
        RateLimited annotation = method.getMethodAnnotation(RateLimited.class);

        String policy;
        if (annotation != null) {
            policy = user.isEmpty() && !annotation.anonymous().isEmpty() ? annotation.anonymous() : annotation.value();
        } else if (request.getRequestURI().startsWith("/api/")) {
            policy = DEFAULT_API_POLICY;
        } else {
            return true;
        }

        String subject = user.map(u -> "u:" + u.id()).orElseGet(() -> "ip:" + request.getRemoteAddr());
        Decision decision = rateLimitService.check(policy, subject);
        if (decision.enforced()) {
            response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
            response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
            response.setHeader("X-RateLimit-Reset", String.valueOf(decision.resetSeconds()));
        }
        if (!decision.allowed()) {
            response.setHeader("Retry-After", String.valueOf(Math.max(1, decision.retryAfterSeconds())));
            throw new RateLimitExceededException(decision);
        }
        return true;
    }
}
