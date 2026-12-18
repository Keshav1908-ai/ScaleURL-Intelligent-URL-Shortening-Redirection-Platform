package com.scaleurl.support;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.scaleurl.config.AppProperties;

/** Builds {@link AppProperties} mirroring application.yml defaults, for unit tests without Spring. */
public final class TestProperties {

    private TestProperties() {
    }

    public static AppProperties defaults() {
        return build("http://localhost:8080", new AppProperties.UrlRules(2048, false, List.of()));
    }

    public static AppProperties withBaseUrl(String baseUrl) {
        return build(baseUrl, new AppProperties.UrlRules(2048, false, List.of()));
    }

    public static AppProperties withUrlRules(int maxLength, boolean allowPrivate, List<String> blocked) {
        return build("http://localhost:8080", new AppProperties.UrlRules(maxLength, allowPrivate, blocked));
    }

    private static AppProperties build(String baseUrl, AppProperties.UrlRules urlRules) {
        return new AppProperties(
                baseUrl,
                "http://localhost:5173",
                new AppProperties.Cors(List.of("http://localhost:5173")),
                new AppProperties.Jwt("unit-test-secret-0123456789-abcdefghijklmnop", false, "scaleurl",
                        Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofDays(1), "scaleurl_rt", false,
                        Duration.ofSeconds(10)),
                new AppProperties.ShortCode(7, 5, 12, 8),
                new AppProperties.Alias(3, 50, List.of("api", "admin", "dashboard", "login", "actuator")),
                urlRules,
                new AppProperties.Links(Duration.ofDays(3650), Duration.ofMinutes(1)),
                new AppProperties.Guest(true, Duration.ofDays(7), Duration.ofDays(30)),
                new AppProperties.Cache("scaleurl", Duration.ofHours(1), Duration.ofSeconds(60),
                        Duration.ofMinutes(5), Duration.ofSeconds(5)),
                new AppProperties.Analytics(null, Duration.ofSeconds(10), 1000, Duration.ofMillis(100), 100, 1, false,
                        "CF-IPCountry", Duration.ofDays(400)),
                new AppProperties.RateLimit(true, Map.of(
                        "auth", new AppProperties.RateLimit.Policy(10, Duration.ofMinutes(1)))),
                new AppProperties.Cleanup("-", 0),
                new AppProperties.Admin(null, null, "Administrator"),
                new AppProperties.Mail(false, Duration.ofMinutes(30)));
    }
}
