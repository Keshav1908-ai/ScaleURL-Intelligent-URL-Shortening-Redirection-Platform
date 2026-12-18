package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.support.IntegrationTestBase;

/** Runs with deliberately small limits and click de-duplication switched on. */
@TestPropertySource(properties = {
        "app.rate-limit.policies.auth.limit=3",
        "app.rate-limit.policies.create-guest.limit=2",
        "app.rate-limit.policies.create-user.limit=5",
        "app.analytics.dedupe-window=10s",
})
class RateLimitAndDedupeIT extends IntegrationTestBase {

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder loginFrom(String ip)
            throws Exception {
        return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", "nobody@example.com", "password", "Whatever123")))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                });
    }

    @Test
    void authEndpointsAreLimitedPerIpWith429AndHeaders() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(loginFrom("203.0.113.50"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-RateLimit-Limit", "3"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(2 - i)));
        }
        mvc.perform(loginFrom("203.0.113.50"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().string("X-RateLimit-Remaining", "0"));
        // Another client is unaffected.
        mvc.perform(loginFrom("203.0.113.51")).andExpect(status().isUnauthorized());
        // Blocked requests are counted for the admin dashboard.
        String statsKey = redis.keys("scaleurl:rl:stats:*").iterator().next();
        assertThat(redis.opsForHash().get(statsKey, "auth")).isEqualTo("1");
    }

    @Test
    void guestsGetStricterCreationLimitsThanUsers() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/urls").contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("originalUrl", "https://example.com/g" + i))))
                    .andExpect(status().isCreated());
        }
        mvc.perform(post("/api/v1/urls").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl", "https://example.com/g3"))))
                .andExpect(status().isTooManyRequests());

        // Same IP, but authenticated: limited per user with the larger quota.
        Session session = register("ratelimited@example.com");
        for (int i = 0; i < 5; i++) {
            createLink(session, "https://example.com/u" + i);
        }
        mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl", "https://example.com/u6"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void rapidRepeatClicksBySameVisitorAreCountedOnce() throws Exception {
        Session session = register("dedupe@example.com");
        JsonNode link = createLink(session, "https://example.com/dedupe");
        UUID id = UUID.fromString(link.get("id").asText());
        String code = link.get("shortCode").asText();

        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/" + code).header(HttpHeaders.USER_AGENT, "SameBrowser/1.0").with(r -> {
                r.setRemoteAddr("198.51.100.1");
                return r;
            })).andExpect(status().isFound());
        }
        mvc.perform(get("/" + code).header(HttpHeaders.USER_AGENT, "SameBrowser/1.0").with(r -> {
            r.setRemoteAddr("198.51.100.2");
            return r;
        })).andExpect(status().isFound());

        awaitClickCount(id, 2);
        Thread.sleep(300);
        assertThat(clickCount(id)).isEqualTo(2);
        assertThat(clickEvents(id)).isEqualTo(2);
    }
}
