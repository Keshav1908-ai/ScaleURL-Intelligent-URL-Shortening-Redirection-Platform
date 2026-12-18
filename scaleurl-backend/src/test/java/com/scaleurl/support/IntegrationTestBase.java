package com.scaleurl.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Base for integration tests: full Spring context against real PostgreSQL and
 * Redis. Each test starts from empty tables and an empty Redis database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "Str0ngPassw0rd";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected StringRedisTemplate redis;

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestInfrastructure::jdbcUrl);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", TestInfrastructure::redisPort);
    }

    @BeforeEach
    void resetState() {
        jdbc.execute("TRUNCATE users, user_preferences, urls, click_events, refresh_tokens, "
                + "password_reset_tokens, audit_logs CASCADE");
        flushRedis();
    }

    protected void flushRedis() {
        try (RedisConnection connection = redis.getRequiredConnectionFactory().getConnection()) {
            connection.serverCommands().flushDb();
        } catch (RuntimeException ignored) {
            // RedisDownIT points at a closed port on purpose
        }
    }

    // ------------------------------------------------------------- helpers

    public record Session(String accessToken, String refreshCookie, UUID userId, String email) {
        public String bearer() {
            return "Bearer " + accessToken;
        }
    }

    protected static String uniqueEmail() {
        return "user" + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    protected Session register() throws Exception {
        return register(uniqueEmail());
    }

    protected Session register(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Test User", "email", email, "password", PASSWORD))))
                .andExpect(status().isCreated())
                .andReturn();
        return session(result);
    }

    protected Session session(MvcResult result) throws Exception {
        JsonNode data = body(result).get("data");
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String cookieValue = setCookie == null ? null : setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
        return new Session(data.get("accessToken").asText(), cookieValue,
                UUID.fromString(data.get("user").get("id").asText()), data.get("user").get("email").asText());
    }

    protected JsonNode createLink(Session session, Map<String, Object> request) throws Exception {
        var builder = post("/api/v1/urls").contentType(MediaType.APPLICATION_JSON).content(json(request));
        if (session != null) {
            builder.header(HttpHeaders.AUTHORIZATION, session.bearer());
        }
        MvcResult result = mvc.perform(builder).andExpect(status().isCreated()).andReturn();
        return body(result).get("data");
    }

    protected JsonNode createLink(Session session, String url) throws Exception {
        return createLink(session, Map.of("originalUrl", url));
    }

    protected String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    protected JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    protected long clickCount(UUID urlId) {
        Long count = jdbc.queryForObject("SELECT click_count FROM urls WHERE id = ?", Long.class, urlId);
        return count == null ? 0 : count;
    }

    protected void awaitClickCount(UUID urlId, long expected) {
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(50))
                .until(() -> clickCount(urlId) >= expected);
    }

    protected long clickEvents(UUID urlId) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM click_events WHERE url_id = ?", Long.class, urlId);
        return count == null ? 0 : count;
    }
}
