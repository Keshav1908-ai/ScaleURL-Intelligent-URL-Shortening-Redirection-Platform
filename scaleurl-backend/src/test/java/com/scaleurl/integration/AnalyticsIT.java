package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.support.IntegrationTestBase;

/** Analytics numbers must come exclusively from recorded redirects. */
class AnalyticsIT extends IntegrationTestBase {

    private static final String IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";
    private static final String WINDOWS_CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String MAC_FIREFOX = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14.5; rv:133.0) Gecko/20100101 Firefox/133.0";

    private void visit(String code, String userAgent, String referer, String country, String ip) throws Exception {
        var request = get("/" + code).header(HttpHeaders.USER_AGENT, userAgent).with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (referer != null) {
            request.header(HttpHeaders.REFERER, referer);
        }
        if (country != null) {
            request.header("CF-IPCountry", country);
        }
        mvc.perform(request).andExpect(status().isFound());
    }

    @Test
    void overviewAndBreakdownsReflectRecordedClicks() throws Exception {
        Session session = register();
        JsonNode first = createLink(session, java.util.Map.of("originalUrl", "https://example.com/a", "title", "Alpha"));
        JsonNode second = createLink(session, java.util.Map.of("originalUrl", "https://example.com/b", "title", "Beta"));
        JsonNode untouched = createLink(session, "https://example.com/c");
        String a = first.get("shortCode").asText();
        String b = second.get("shortCode").asText();

        // 3 visitors on A (one visits twice), 1 visitor on B.
        visit(a, IPHONE, "https://t.co/xyz", "IN", "203.0.113.10");
        visit(a, IPHONE, "https://t.co/xyz", "IN", "203.0.113.10");
        visit(a, WINDOWS_CHROME, "https://www.google.com/search?q=x", "US", "198.51.100.7");
        visit(a, MAC_FIREFOX, null, "DE", "192.0.2.44");
        visit(b, WINDOWS_CHROME, null, "US", "198.51.100.7");

        UUID aId = UUID.fromString(first.get("id").asText());
        UUID bId = UUID.fromString(second.get("id").asText());
        awaitClickCount(aId, 4);
        awaitClickCount(bId, 1);

        mvc.perform(get("/api/v1/analytics/overview").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("period", "7d").param("tz", "Asia/Kolkata"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLinks").value(3))
                .andExpect(jsonPath("$.data.activeLinks").value(3))
                .andExpect(jsonPath("$.data.totalClicks").value(5))
                .andExpect(jsonPath("$.data.clicks.current").value(5))
                .andExpect(jsonPath("$.data.clicks.previous").value(0))
                .andExpect(jsonPath("$.data.uniqueVisitors.current").value(3))
                .andExpect(jsonPath("$.data.todayClicks").value(5))
                .andExpect(jsonPath("$.data.linksCreated.current").value(3))
                .andExpect(jsonPath("$.data.range.timeZone").value("Asia/Kolkata"));

        mvc.perform(get("/api/v1/analytics/devices").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data.totalClicks").value(5))
                .andExpect(jsonPath("$.data.items[0].label").value("Desktop"))
                .andExpect(jsonPath("$.data.items[0].clicks").value(3))
                .andExpect(jsonPath("$.data.items[0].share").value(60.0))
                .andExpect(jsonPath("$.data.items[1].label").value("Mobile"));
        mvc.perform(get("/api/v1/analytics/referrers").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("urlId", aId.toString()))
                .andExpect(jsonPath("$.data.totalClicks").value(4))
                .andExpect(jsonPath("$.data.items[0].label").value("t.co"))
                .andExpect(jsonPath("$.data.items[0].clicks").value(2));
        // IN and US tie on 2 clicks (ties sort alphabetically); DE has 1.
        mvc.perform(get("/api/v1/analytics/geography").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].label").value("IN"))
                .andExpect(jsonPath("$.data.items[0].clicks").value(2))
                .andExpect(jsonPath("$.data.items[0].uniqueVisitors").value(1))
                .andExpect(jsonPath("$.data.items[1].label").value("US"))
                .andExpect(jsonPath("$.data.items[1].clicks").value(2))
                .andExpect(jsonPath("$.data.items[2].label").value("DE"));
        mvc.perform(get("/api/v1/analytics/browsers").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data.items.length()").value(3));
        mvc.perform(get("/api/v1/analytics/operating-systems").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data.items.length()").value(3));

        mvc.perform(get("/api/v1/analytics/top-links").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data[0].shortCode").value(a))
                .andExpect(jsonPath("$.data[0].rangeClicks").value(4))
                .andExpect(jsonPath("$.data[1].shortCode").value(b))
                .andExpect(jsonPath("$.data[2].id").value(untouched.get("id").asText()))
                .andExpect(jsonPath("$.data[2].rangeClicks").value(0));

        mvc.perform(get("/api/v1/analytics/activity").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(jsonPath("$.data.length()").value(8))
                .andExpect(jsonPath("$.data[?(@.type == 'CLICK')]").isNotEmpty())
                .andExpect(jsonPath("$.data[?(@.type == 'LINK_CREATED')]").isNotEmpty());
    }

    @Test
    void trafficSeriesIsGapFilledAndSumsToTotal() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/series");
        UUID id = UUID.fromString(link.get("id").asText());
        for (int i = 0; i < 3; i++) {
            visit(link.get("shortCode").asText(), WINDOWS_CHROME, null, null, "198.51.100." + i);
        }
        awaitClickCount(id, 3);

        var result = mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("period", "30d").param("granularity", "day"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalClicks").value(3))
                .andExpect(jsonPath("$.data.range.granularity").value("day"))
                .andReturn();
        JsonNode points = body(result).get("data").get("points");
        assertThat(points.size()).isEqualTo(30);
        long sum = 0;
        for (JsonNode p : points) {
            sum += p.get("clicks").asLong();
        }
        assertThat(sum).isEqualTo(3);
        assertThat(points.get(points.size() - 1).get("clicks").asLong()).isEqualTo(3);

        mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("period", "24h"))
                .andExpect(jsonPath("$.data.range.granularity").value("hour"))
                .andExpect(jsonPath("$.data.totalClicks").value(3));
    }

    @Test
    void perLinkAnalyticsBundlesEverything() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, java.util.Map.of("originalUrl", "https://example.com/one", "title", "One"));
        visit(link.get("shortCode").asText(), IPHONE, "https://news.ycombinator.com/item?id=1", "GB", "192.0.2.1");
        visit(link.get("shortCode").asText(), WINDOWS_CHROME, null, null, "192.0.2.2");
        awaitClickCount(UUID.fromString(link.get("id").asText()), 2);

        mvc.perform(get("/api/v1/analytics/urls/" + link.get("id").asText())
                        .header(HttpHeaders.AUTHORIZATION, session.bearer()).param("period", "7d"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.link.title").value("One"))
                .andExpect(jsonPath("$.data.clicks").value(2))
                .andExpect(jsonPath("$.data.uniqueVisitors").value(2))
                .andExpect(jsonPath("$.data.todayClicks").value(2))
                .andExpect(jsonPath("$.data.series.length()").value(7))
                .andExpect(jsonPath("$.data.devices.length()").value(2))
                .andExpect(jsonPath("$.data.countries[?(@.label == 'Unknown')].clicks").value(1))
                .andExpect(jsonPath("$.data.referrers[?(@.label == 'Direct')].clicks").value(1))
                .andExpect(jsonPath("$.data.recentClicks.length()").value(2));
    }

    @Test
    void emptyAccountsProduceZerosNotErrors() throws Exception {
        Session session = register();
        mvc.perform(get("/api/v1/analytics/overview").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLinks").value(0))
                .andExpect(jsonPath("$.data.clicks.current").value(0))
                .andExpect(jsonPath("$.data.clicks.changePercent").doesNotExist());
    }

    @Test
    void invalidRangesAreRejected() throws Exception {
        Session session = register();
        mvc.perform(get("/api/v1/analytics/overview").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("tz", "+05:30"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("from", "2026-01-10T00:00:00Z").param("to", "2026-01-01T00:00:00Z"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("period", "90d").param("granularity", "hour"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/analytics/overview").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("period", "5y"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customRangeExcludesClicksOutsideIt() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/range");
        UUID id = UUID.fromString(link.get("id").asText());
        visit(link.get("shortCode").asText(), WINDOWS_CHROME, null, null, "192.0.2.9");
        awaitClickCount(id, 1);
        jdbc.update("UPDATE click_events SET clicked_at = '2026-01-15T12:00:00Z' WHERE url_id = ?", id);

        mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("from", "2026-01-01T00:00:00Z").param("to", "2026-02-01T00:00:00Z"))
                .andExpect(jsonPath("$.data.totalClicks").value(1))
                .andExpect(jsonPath("$.data.points.length()").value(31));
        mvc.perform(get("/api/v1/analytics/traffic").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .param("from", "2026-02-01T00:00:00Z").param("to", "2026-03-01T00:00:00Z"))
                .andExpect(jsonPath("$.data.totalClicks").value(0));
    }
}
