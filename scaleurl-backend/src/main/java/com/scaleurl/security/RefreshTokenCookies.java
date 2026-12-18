package com.scaleurl.security;

import java.time.Duration;
import java.util.Optional;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The refresh token lives only in an HttpOnly, SameSite=Strict cookie scoped
 * to the auth endpoints, so page scripts can never read it and it is not sent
 * on cross-site requests.
 */
@Component
public class RefreshTokenCookies {

    static final String PATH = "/api/v1/auth";

    private final AppProperties.Jwt jwt;

    public RefreshTokenCookies(AppProperties properties) {
        this.jwt = properties.jwt();
    }

    public ResponseCookie create(String token, boolean persistent) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(jwt.cookieName(), token)
                .httpOnly(true)
                .secure(jwt.cookieSecure())
                .sameSite("Strict")
                .path(PATH);
        if (persistent) {
            builder.maxAge(jwt.refreshTokenTtl());
        }
        return builder.build();
    }

    public ResponseCookie clear() {
        return ResponseCookie.from(jwt.cookieName(), "")
                .httpOnly(true)
                .secure(jwt.cookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(Duration.ZERO)
                .build();
    }

    public Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (jwt.cookieName().equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }
}
