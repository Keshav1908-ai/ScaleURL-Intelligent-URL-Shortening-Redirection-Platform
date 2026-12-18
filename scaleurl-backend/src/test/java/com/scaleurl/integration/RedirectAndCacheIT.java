package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.awaitility.Awaitility;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.scheduler.ExpiredUrlCleanupScheduler;
import com.scaleurl.service.CacheService;
import com.scaleurl.support.IntegrationTestBase;

class RedirectAndCacheIT extends IntegrationTestBase {

    @Autowired
    CacheService cacheService;
    @Autowired
    ExpiredUrlCleanupScheduler cleanupScheduler;

    private String key(String code) {
        return cacheService.key(code);
    }

    @Test
    void redirectsWith302AndNoStoreCaching() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/landing?utm=1");
        mvc.perform(get("/" + link.get("shortCode").asText()))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/landing?utm=1"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, Matchers.containsString("no-store")));
    }

    @Test
    void creationWritesThroughToCacheAndHitsAvoidTheDatabase() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/original");
        String code = link.get("shortCode").asText();
        assertThat(redis.opsForHash().get(key(code), "u")).isEqualTo("https://example.com/original");

        // Change the row behind the application's back. A cache hit must not consult PostgreSQL,
        // so the redirect still serves the cached destination — proof the DB was skipped.
        jdbc.update("UPDATE urls SET original_url = 'https://example.com/changed-directly' WHERE short_code = ?", code);
        long hitsBefore = cacheService.stats().hits();
        mvc.perform(get("/" + code))
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/original"));
        assertThat(cacheService.stats().hits()).isEqualTo(hitsBefore + 1);

        // After eviction the next request misses, reads PostgreSQL and repopulates the cache.
        redis.delete(key(code));
        long missesBefore = cacheService.stats().misses();
        mvc.perform(get("/" + code))
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/changed-directly"));
        assertThat(cacheService.stats().misses()).isEqualTo(missesBefore + 1);
        assertThat(redis.opsForHash().get(key(code), "u")).isEqualTo("https://example.com/changed-directly");
    }

    @Test
    void updatesInvalidateCacheImmediately() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/v1");
        String code = link.get("shortCode").asText();
        mvc.perform(get("/" + code)).andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v1"));

        mvc.perform(put("/api/v1/urls/" + link.get("id").asText()).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("originalUrl", "https://example.com/v2"))))
                .andExpect(status().isOk());

        mvc.perform(get("/" + code)).andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v2"));
        assertThat(redis.opsForHash().get(key(code), "v")).isEqualTo("1");
    }

    @Test
    void staleReaderCannotOverwriteNewerCacheEntry() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/v1");
        String code = link.get("shortCode").asText();
        mvc.perform(put("/api/v1/urls/" + link.get("id").asText()).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("originalUrl", "https://example.com/v2"))))
                .andExpect(status().isOk());

        // A slow reader that loaded version 0 before the update now tries to populate the cache.
        cacheService.cacheIfNewer(new CacheService.CachedLink(CacheService.State.PRESENT,
                java.util.UUID.fromString(link.get("id").asText()), "https://example.com/v1", true, null, 0), code);

        assertThat(redis.opsForHash().get(key(code), "u")).isEqualTo("https://example.com/v2");
        mvc.perform(get("/" + code)).andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v2"));
    }

    @Test
    void disabledLinksReturn410AndReEnablingRestoresRedirect() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/toggle");
        String code = link.get("shortCode").asText();
        String statusUrl = "/api/v1/urls/" + link.get("id").asText() + "/status";

        mvc.perform(patch(statusUrl).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", false))))
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        mvc.perform(get("/" + code).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("LINK_DISABLED"));

        mvc.perform(patch(statusUrl).header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", true))))
                .andExpect(status().isOk());
        mvc.perform(get("/" + code)).andExpect(status().isFound());
    }

    @Test
    void expiredLinksReturn410AndAreRemovedFromCache() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/soon-gone");
        String code = link.get("shortCode").asText();
        mvc.perform(get("/" + code)).andExpect(status().isFound());

        jdbc.update("UPDATE urls SET expires_at = now() - interval '1 second' WHERE short_code = ?", code);
        // Simulate a cache entry that has not yet hit its TTL but whose link has expired.
        redis.opsForHash().put(key(code), "e", String.valueOf(System.currentTimeMillis() - 1000));

        mvc.perform(get("/" + code).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("LINK_EXPIRED"))
                .andExpect(jsonPath("$.message").value("This link has expired"));
        assertThat(redis.hasKey(key(code))).isFalse();
        // Database fallback reaches the same verdict.
        mvc.perform(get("/" + code).accept(MediaType.APPLICATION_JSON)).andExpect(status().isGone());
    }

    @Test
    void cleanupSchedulerEvictsNewlyExpiredLinksButKeepsTheirAnalytics() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/cleanup");
        String code = link.get("shortCode").asText();
        mvc.perform(get("/" + code)).andExpect(status().isFound());
        awaitClickCount(java.util.UUID.fromString(link.get("id").asText()), 1);
        jdbc.update("UPDATE urls SET expires_at = now() - interval '1 minute' WHERE short_code = ?", code);

        cleanupScheduler.run();

        assertThat(redis.hasKey(key(code))).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM urls", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM click_events", Integer.class)).isEqualTo(1);
    }

    @Test
    void unknownCodesReturn404AndAreNegativelyCached() throws Exception {
        mvc.perform(get("/does-not-exist").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("LINK_NOT_FOUND"));
        assertThat(redis.opsForHash().get(key("does-not-exist"), "s")).isEqualTo("MISSING");

        long negativeBefore = cacheService.stats().negativeHits();
        mvc.perform(get("/does-not-exist").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        assertThat(cacheService.stats().negativeHits()).isEqualTo(negativeBefore + 1);
    }

    @Test
    void mixedCaseUnknownCodesAreAlsoTriedLowerCase() throws Exception {
        mvc.perform(get("/NoSuchCode").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        assertThat(redis.hasKey(key("NoSuchCode"))).isTrue();
        assertThat(redis.hasKey(key("nosuchcode"))).isTrue();
    }

    @Test
    void creatingAliasReplacesNegativeCacheEntry() throws Exception {
        mvc.perform(get("/brand-new").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        createLink(register(), Map.of("originalUrl", "https://example.com/new", "customAlias", "brand-new"));
        mvc.perform(get("/brand-new")).andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/new"));
    }

    @Test
    void deletedLinksLeaveTombstoneAndReturn404() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, Map.of("originalUrl", "https://example.com/del", "customAlias", "to-delete"));
        mvc.perform(get("/to-delete")).andExpect(status().isFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/urls/" + link.get("id").asText())
                        .header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk());
        assertThat(redis.opsForHash().get(key("to-delete"), "s")).isEqualTo("DELETED");
        mvc.perform(get("/to-delete").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());

        // The alias becomes available again; re-creating it replaces the tombstone.
        createLink(session, Map.of("originalUrl", "https://example.com/again", "customAlias", "to-delete"));
        mvc.perform(get("/to-delete")).andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/again"));
    }

    @Test
    void browsersGetFriendlyHtmlErrorPages() throws Exception {
        mvc.perform(get("/missing-link").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(Matchers.containsString("Link not found")));
    }

    @Test
    void mixedCaseAliasRedirects() throws Exception {
        createLink(register(), Map.of("originalUrl", "https://example.com/case", "customAlias", "my-portfolio"));
        mvc.perform(get("/My-Portfolio")).andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/case"));
    }

    @Test
    void redirectRecordsClickAsynchronously() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/tracked");
        java.util.UUID id = java.util.UUID.fromString(link.get("id").asText());
        mvc.perform(get("/" + link.get("shortCode").asText())
                        .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) Version/17.5 Mobile/15E148 Safari/604.1")
                        .header(HttpHeaders.REFERER, "https://www.twitter.com/some/post")
                        .header("CF-IPCountry", "in"))
                .andExpect(status().isFound());

        awaitClickCount(id, 1);
        Awaitility.await().until(() -> clickEvents(id) == 1);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM click_events WHERE url_id = ?", id);
        assertThat(row.get("device_type")).isEqualTo("Mobile");
        assertThat(row.get("browser")).isEqualTo("Safari");
        assertThat(row.get("operating_system")).isEqualTo("iOS");
        assertThat(row.get("referrer")).isEqualTo("twitter.com");
        assertThat(row.get("country")).isEqualTo("IN");
        assertThat((String) row.get("visitor_hash")).hasSize(64).doesNotContain("127.0.0.1");
    }
}
