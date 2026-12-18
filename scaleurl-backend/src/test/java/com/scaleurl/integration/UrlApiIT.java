package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.support.IntegrationTestBase;

class UrlApiIT extends IntegrationTestBase {

    @Test
    void createsGeneratedShortLink() throws Exception {
        Session session = register();
        MvcResult result = mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl",
                                "https://example.com/products/electronics/smartphones/model-details?id=12345"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.customAlias").value(false))
                .andExpect(jsonPath("$.data.expiresAt").doesNotExist())
                .andReturn();
        JsonNode data = body(result).get("data");
        assertThat(data.get("shortCode").asText()).matches("[0-9A-Za-z]{7}");
        assertThat(data.get("shortUrl").asText()).isEqualTo("http://localhost:8080/" + data.get("shortCode").asText());
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith(data.get("id").asText());
    }

    @Test
    void createsCustomAliasNormalizedToLowerCase() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, Map.of("originalUrl", "https://example.com/me", "customAlias", "My-Portfolio",
                "title", "Portfolio"));
        assertThat(link.get("shortCode").asText()).isEqualTo("my-portfolio");
        assertThat(link.get("customAlias").asBoolean()).isTrue();
        assertThat(link.get("title").asText()).isEqualTo("Portfolio");
    }

    @Test
    void duplicateAliasIsRejectedWith409EvenAcrossUsersAndCase() throws Exception {
        createLink(register(), Map.of("originalUrl", "https://example.com/a", "customAlias", "launch"));
        mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, register().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl", "https://example.com/b", "customAlias", "LAUNCH"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ALIAS_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM urls", Integer.class)).isEqualTo(1);
    }

    @Test
    void invalidDestinationsAndAliasesAreRejectedWith400() throws Exception {
        Session session = register();
        for (Map<String, Object> body : List.<Map<String, Object>>of(
                Map.of("originalUrl", "javascript:alert(1)"),
                Map.of("originalUrl", "not a url"),
                Map.of("originalUrl", "http://169.254.169.254/latest"),
                Map.of("originalUrl", "https://example.com", "customAlias", "api"),
                Map.of("originalUrl", "https://example.com", "customAlias", "bad alias!"),
                Map.of("originalUrl", "https://example.com", "expiresAt", "2001-01-01T00:00:00Z"),
                Map.of("originalUrl", "https://example.com", "expiresAt", "tomorrow"))) {
            mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                            .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.errorCode").exists());
        }
    }

    @Test
    void aliasAvailabilityCheck() throws Exception {
        createLink(register(), Map.of("originalUrl", "https://example.com", "customAlias", "taken-one"));
        mvc.perform(get("/api/v1/urls/check-alias").param("alias", "Taken-One"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.alias").value("taken-one"));
        mvc.perform(get("/api/v1/urls/check-alias").param("alias", "fresh-one"))
                .andExpect(jsonPath("$.data.available").value(true));
        mvc.perform(get("/api/v1/urls/check-alias").param("alias", "dashboard"))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.reason").value("This alias is reserved by the system"));
    }

    @Test
    void guestLinksExpireByDefaultAndCannotExceedGuestMaximum() throws Exception {
        JsonNode link = createLink(null, Map.of("originalUrl", "https://example.com/guest"));
        Instant expiresAt = Instant.parse(link.get("expiresAt").asText());
        assertThat(Duration.between(Instant.now(), expiresAt)).isBetween(Duration.ofDays(6), Duration.ofDays(7));
        assertThat(jdbc.queryForObject("SELECT user_id FROM urls", String.class)).isNull();

        mvc.perform(post("/api/v1/urls").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl", "https://example.com",
                                "expiresAt", Instant.now().plus(Duration.ofDays(60)).toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_EXPIRATION"));
    }

    @Test
    void listingSupportsSearchFilterSortAndPagination() throws Exception {
        Session session = register();
        for (int i = 0; i < 12; i++) {
            createLink(session, Map.of("originalUrl", "https://example.com/page-" + i, "title", "Item " + i));
        }
        createLink(session, Map.of("originalUrl", "https://docs.spring.io/guide", "customAlias", "spring-docs"));
        JsonNode toDisable = createLink(session, "https://example.com/disabled");
        mvc.perform(patch("/api/v1/urls/" + toDisable.get("id").asText() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", false))))
                .andExpect(status().isOk());
        JsonNode expiring = createLink(session, "https://example.com/expired");
        jdbc.update("UPDATE urls SET expires_at = now() - interval '1 hour' WHERE id = ?::uuid",
                expiring.get("id").asText());
        // Someone else's link must never show up.
        createLink(register(), Map.of("originalUrl", "https://example.com/other", "title", "Item other"));

        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("page", "0").param("size", "5"))
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andExpect(jsonPath("$.data.totalItems").value(15))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andExpect(jsonPath("$.data.hasNext").value(true));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("q", "SPRING"))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].shortCode").value("spring-docs"));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("q", "100%_"))
                .andExpect(jsonPath("$.data.totalItems").value(0));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("status", "disabled"))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].status").value("DISABLED"));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("status", "expired"))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].status").value("EXPIRED"));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("status", "active"))
                .andExpect(jsonPath("$.data.totalItems").value(13));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer()).param("status", "bogus"))
                .andExpect(status().isBadRequest());

        jdbc.update("UPDATE urls SET click_count = 42 WHERE short_code = 'spring-docs'");
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("sort", "clicks").param("direction", "desc"))
                .andExpect(jsonPath("$.data.items[0].shortCode").value("spring-docs"))
                .andExpect(jsonPath("$.data.items[0].clickCount").value(42));
    }

    @Test
    void usersCannotSeeOrModifyOtherUsersLinks() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/private");
        Session intruder = register();
        String id = link.get("id").asText();

        mvc.perform(get("/api/v1/urls/" + id).header(HttpHeaders.AUTHORIZATION, intruder.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/urls/" + id).header(HttpHeaders.AUTHORIZATION, intruder.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("originalUrl", "https://evil.example"))))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/urls/" + id).header(HttpHeaders.AUTHORIZATION, intruder.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/analytics/urls/" + id).header(HttpHeaders.AUTHORIZATION, intruder.bearer()))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT original_url FROM urls WHERE id = ?::uuid", String.class, id))
                .isEqualTo("https://example.com/private");
    }

    @Test
    void updateChangesDestinationTitleAndExpiry() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, Map.of("originalUrl", "https://example.com/v1", "title", "Old"));
        Instant expiry = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.SECONDS);

        mvc.perform(put("/api/v1/urls/" + link.get("id").asText()).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("originalUrl", "https://example.com/v2", "title", "New",
                                "expiresAt", expiry.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.originalUrl").value("https://example.com/v2"))
                .andExpect(jsonPath("$.data.title").value("New"))
                .andExpect(jsonPath("$.data.expiresAt").value(expiry.toString()))
                .andExpect(jsonPath("$.data.shortCode").value(link.get("shortCode").asText()));

        Map<String, Object> clearExpiry = new HashMap<>();
        clearExpiry.put("originalUrl", "https://example.com/v2");
        clearExpiry.put("expiresAt", null);
        mvc.perform(put("/api/v1/urls/" + link.get("id").asText()).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(clearExpiry)))
                .andExpect(jsonPath("$.data.expiresAt").doesNotExist())
                .andExpect(jsonPath("$.data.title").doesNotExist());
    }

    @Test
    void deleteAndBulkDelete() throws Exception {
        Session session = register();
        JsonNode a = createLink(session, "https://example.com/a");
        JsonNode b = createLink(session, "https://example.com/b");
        JsonNode c = createLink(session, "https://example.com/c");
        JsonNode foreign = createLink(register(), "https://example.com/foreign");

        mvc.perform(delete("/api/v1/urls/" + a.get("id").asText()).header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/urls/bulk-delete").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("ids", List.of(b.get("id").asText(), c.get("id").asText(),
                                foreign.get("id").asText(), UUID.randomUUID().toString())))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requested").value(4))
                .andExpect(jsonPath("$.data.deleted").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM urls", Integer.class)).isEqualTo(1);
        mvc.perform(get("/" + a.get("shortCode").asText()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedJsonAndUnknownIdsUseStandardErrorEnvelope() throws Exception {
        Session session = register();
        mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST"));
        mvc.perform(get("/api/v1/urls/not-a-uuid").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/urls/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("LINK_NOT_FOUND"));
    }
}
