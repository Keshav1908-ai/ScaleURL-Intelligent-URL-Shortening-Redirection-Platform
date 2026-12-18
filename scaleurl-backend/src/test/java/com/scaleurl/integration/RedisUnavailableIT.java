package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.service.CacheService;
import com.scaleurl.support.IntegrationTestBase;
import com.scaleurl.support.TestInfrastructure;

/**
 * Redis is an optimisation, not a dependency: with Redis unreachable every
 * core flow must keep working from PostgreSQL alone.
 */
class RedisUnavailableIT extends IntegrationTestBase {

    private static final int DEAD_PORT = TestInfrastructure.freePort();

    @DynamicPropertySource
    static void deadRedis(DynamicPropertyRegistry registry) {
        // spring.data.redis.url takes precedence over the host/port registered by the base class.
        registry.add("spring.data.redis.url", () -> "redis://127.0.0.1:" + DEAD_PORT);
        registry.add("spring.data.redis.timeout", () -> "200ms");
        registry.add("spring.data.redis.connect-timeout", () -> "200ms");
    }

    @Autowired
    CacheService cacheService;

    @Test
    void createRedirectAndAnalyticsWorkWithoutRedis() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/no-redis");
        String code = link.get("shortCode").asText();

        long start = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            mvc.perform(get("/" + code))
                    .andExpect(status().isFound())
                    .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/no-redis"));
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        // The shared circuit breaker is open (whichever Redis client failed first tripped it),
        // so every lookup was served as a cache miss straight from PostgreSQL.
        assertThat(cacheService.stats().available()).isFalse();
        assertThat(cacheService.stats().misses()).isGreaterThanOrEqualTo(20);
        assertThat(cacheService.stats().hits()).isZero();
        // The failure back-off means we do not pay a Redis timeout on every redirect.
        assertThat(elapsedMs).isLessThan(20 * 200);

        mvc.perform(get("/missing-code").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        // Health stays HTTP 200 but reports the degraded mode.
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status")
                        .value("DEGRADED"));
        // Clicks are still recorded (de-duplication is skipped while Redis is down).
        awaitClickCount(UUID.fromString(link.get("id").asText()), 20);
    }
}
