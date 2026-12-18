package com.scaleurl.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.support.IntegrationTestBase;

class AdminIT extends IntegrationTestBase {

    private Session admin() throws Exception {
        Session session = register();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", session.userId());
        // Roles live in the access token: sign in again to receive an ADMIN token.
        return session(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", session.email(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn());
    }

    @Test
    void regularUsersAreForbidden() throws Exception {
        Session user = register();
        for (String path : new String[]{"/api/v1/admin/overview", "/api/v1/admin/users", "/api/v1/admin/urls",
                "/api/v1/admin/system-health", "/actuator/metrics"}) {
            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        }
        mvc.perform(get("/api/v1/admin/overview")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminSeesPlatformOverviewAndHealth() throws Exception {
        Session admin = admin();
        Session user = register();
        JsonNode link = createLink(user, "https://example.com/admin-view");
        mvc.perform(get("/" + link.get("shortCode").asText())).andExpect(status().isFound());
        awaitClickCount(java.util.UUID.fromString(link.get("id").asText()), 1);

        mvc.perform(get("/api/v1/admin/overview").header(HttpHeaders.AUTHORIZATION, admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalUsers").value(2))
                .andExpect(jsonPath("$.data.totalLinks").value(1))
                .andExpect(jsonPath("$.data.totalRedirects").value(1))
                .andExpect(jsonPath("$.data.redirectsToday").value(1))
                .andExpect(jsonPath("$.data.redirectSeries.length()").value(30))
                .andExpect(jsonPath("$.data.topLinks[0].shortCode").value(link.get("shortCode").asText()));

        mvc.perform(get("/api/v1/admin/system-health").header(HttpHeaders.AUTHORIZATION, admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.database.status").value("UP"))
                .andExpect(jsonPath("$.data.redis.status").value("UP"))
                .andExpect(jsonPath("$.data.rateLimits.policies.auth.limit").exists())
                .andExpect(jsonPath("$.data.clickPipeline.recorded").isNumber())
                .andExpect(jsonPath("$.data.jvm.heapUsedBytes").isNumber());

        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void adminCanManageUsersAndLinks() throws Exception {
        Session admin = admin();
        Session user = register();
        JsonNode link = createLink(user, "https://example.com/moderate");

        mvc.perform(get("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .param("q", user.email().substring(0, 8)))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].linkCount").value(1));

        mvc.perform(get("/api/v1/admin/urls").header(HttpHeaders.AUTHORIZATION, admin.bearer()))
                .andExpect(jsonPath("$.data.items[0].ownerEmail").value(user.email()));

        mvc.perform(patch("/api/v1/admin/urls/" + link.get("id").asText() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", false))))
                .andExpect(jsonPath("$.data.link.status").value("DISABLED"));
        mvc.perform(get("/" + link.get("shortCode").asText()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isGone());

        mvc.perform(patch("/api/v1/admin/users/" + user.userId()).header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", false))))
                .andExpect(jsonPath("$.data.enabled").value(false));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", user.email(), "password", PASSWORD))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"));

        mvc.perform(patch("/api/v1/admin/users/" + admin.userId()).header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("role", "USER"))))
                .andExpect(status().isForbidden());

        mvc.perform(delete("/api/v1/admin/urls/" + link.get("id").asText())
                        .header(HttpHeaders.AUTHORIZATION, admin.bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/audit-log").header(HttpHeaders.AUTHORIZATION, admin.bearer()))
                .andExpect(jsonPath("$.data.items[?(@.action == 'ADMIN_LINK_DELETED')]").isNotEmpty())
                .andExpect(jsonPath("$.data.items[?(@.action == 'ADMIN_USER_UPDATED')]").isNotEmpty());
    }

    @Test
    void publicEndpointsExposeRealPlatformTotals() throws Exception {
        createLink(register(), "https://example.com/public");
        mvc.perform(get("/api/v1/public/config"))
                .andExpect(jsonPath("$.data.shortBaseUrl").value("http://localhost:8080"))
                .andExpect(jsonPath("$.data.aliasMinLength").value(3));
        mvc.perform(get("/api/v1/public/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLinks").isNumber());
    }
}
