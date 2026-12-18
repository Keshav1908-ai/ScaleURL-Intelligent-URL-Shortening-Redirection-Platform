package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.fasterxml.jackson.databind.JsonNode;
import com.scaleurl.service.CacheService;
import com.scaleurl.support.IntegrationTestBase;

/**
 * Concurrency guarantees, exercised over real HTTP against a running server
 * backed by real PostgreSQL and Redis. Every scenario releases all threads at
 * the same instant through a start gate to maximise contention.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConcurrencyIT extends IntegrationTestBase {

    @LocalServerPort
    int port;
    @Autowired
    CacheService cacheService;

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest postJson(String path, Object body, String bearer) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json(body)));
        if (bearer != null) {
            builder.header("Authorization", bearer);
        }
        return builder.build();
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
    }

    /**
     * Runs all tasks concurrently, released together by a start gate, with up to 100 requests
     * in flight (see below).
     */
    private static <T> List<T> race(List<Callable<T>> tasks) throws Exception {
        return race(tasks, Math.min(tasks.size(), 100));
    }

    /**
     * Like {@link #race(List)} but with at most {@code maxInFlight} requests open at
     * once, so very large bursts do not overflow the OS TCP accept backlog
     * (about 200 on Windows loopback) instead of exercising the application.
     */
    private static <T> List<T> race(List<Callable<T>> tasks, int maxInFlight) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        java.util.concurrent.Semaphore inFlight = new java.util.concurrent.Semaphore(maxInFlight);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    gate.await();
                    inFlight.acquire();
                    try {
                        return task.call();
                    } finally {
                        inFlight.release();
                    }
                }));
            }
            gate.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    @Test
    void manyUsersRacingForTheSameAliasProduceExactlyOneWinner() throws Exception {
        int contenders = 50;
        List<Session> sessions = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            sessions.add(register());
        }
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            Session session = sessions.get(i);
            int n = i;
            tasks.add(() -> send(postJson("/api/v1/urls",
                    Map.of("originalUrl", "https://example.com/contender-" + n, "customAlias", "contested"),
                    session.bearer())).statusCode());
        }

        List<Integer> statuses = race(tasks);

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(contenders - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM urls WHERE short_code = 'contested'", Integer.class))
                .isEqualTo(1);
        // The winner's destination is what the alias resolves to.
        String winner = jdbc.queryForObject("SELECT original_url FROM urls WHERE short_code = 'contested'", String.class);
        assertThat(send(get("/contested")).headers().firstValue("Location")).contains(winner);
    }

    @Test
    void sameUserSubmittingTheSameAliasTwiceConcurrently() throws Exception {
        Session session = register();
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> send(postJson("/api/v1/urls",
                    Map.of("originalUrl", "https://example.com/double-submit", "customAlias", "double-submit"),
                    session.bearer())).statusCode());
        }
        List<Integer> statuses = race(tasks);
        assertThat(statuses).containsOnly(201, 409).filteredOn(s -> s == 201).hasSize(1);
    }

    @Test
    void concurrentGeneratedLinksAreAllUnique() throws Exception {
        Session session = register();
        int total = 200;
        List<Callable<JsonNode>> tasks = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            int n = i;
            tasks.add(() -> {
                HttpResponse<String> response = send(postJson("/api/v1/urls",
                        Map.of("originalUrl", "https://example.com/bulk/" + n), session.bearer()));
                assertThat(response.statusCode()).isEqualTo(201);
                return objectMapper.readTree(response.body()).get("data");
            });
        }

        List<JsonNode> links = race(tasks);

        Set<String> codes = new HashSet<>();
        links.forEach(l -> codes.add(l.get("shortCode").asText()));
        assertThat(codes).hasSize(total);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT short_code) FROM urls", Integer.class)).isEqualTo(total);
        // Each code maps to the destination it was created for (no cross-wiring).
        for (JsonNode link : links.subList(0, 20)) {
            assertThat(send(get("/" + link.get("shortCode").asText())).headers().firstValue("Location"))
                    .contains(link.get("originalUrl").asText());
        }
    }

    @Test
    void highVolumeRedirectsAreCorrectAndEveryClickIsCountedOnce() throws Exception {
        JsonNode link = createLink(register(), "https://example.com/hot-link");
        String code = link.get("shortCode").asText();
        UUID id = UUID.fromString(link.get("id").asText());
        int total = 500;

        List<Callable<HttpResponse<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            tasks.add(() -> send(get("/" + code)));
        }
        List<HttpResponse<String>> responses = race(tasks, 100);

        assertThat(responses).allSatisfy(r -> {
            assertThat(r.statusCode()).isEqualTo(302);
            assertThat(r.headers().firstValue("Location")).contains("https://example.com/hot-link");
        });
        // Simultaneous analytics recording: no lost updates on the denormalised counter.
        awaitClickCount(id, total);
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> clickEvents(id) == total);
        Thread.sleep(200);
        assertThat(clickCount(id)).isEqualTo(total);
        assertThat(clickEvents(id)).isEqualTo(total);
    }

    @Test
    void concurrentUpdatesAndReadsLeaveCacheConsistentWithDatabase() throws Exception {
        Session session = register();
        JsonNode link = createLink(session, "https://example.com/version-0");
        String code = link.get("shortCode").asText();
        String id = link.get("id").asText();

        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            int n = i;
            tasks.add(() -> send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/urls/" + id))
                    .header("Content-Type", "application/json")
                    .header("Authorization", session.bearer())
                    .PUT(HttpRequest.BodyPublishers.ofString(json(Map.of("originalUrl", "https://example.com/version-" + n))))
                    .build()).statusCode());
        }
        for (int i = 0; i < 300; i++) {
            tasks.add(() -> {
                // Readers race with writers; some also evict to force database reloads mid-update.
                if (Math.random() < 0.2) {
                    redis.delete(cacheService.key(code));
                }
                return send(get("/" + code)).statusCode();
            });
        }

        List<Integer> statuses = race(tasks, 100);

        // Updates either succeed or are rejected as concurrent modifications — never corrupt data.
        assertThat(statuses).containsOnly(200, 302, 409);
        assertThat(statuses).filteredOn(s -> s == 200).isNotEmpty();

        Map<String, Object> row = jdbc.queryForMap("SELECT original_url, version FROM urls WHERE id = ?::uuid", id);
        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Object cachedUrl = redis.opsForHash().get(cacheService.key(code), "u");
            if (cachedUrl != null) {
                assertThat(cachedUrl).isEqualTo(row.get("original_url"));
                assertThat(redis.opsForHash().get(cacheService.key(code), "v")).isEqualTo(row.get("version").toString());
            }
        });
        assertThat(send(get("/" + code)).headers().firstValue("Location")).contains((String) row.get("original_url"));
    }

    @Test
    void concurrentRegistrationsWithTheSameEmailCreateOneAccount() throws Exception {
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tasks.add(() -> send(postJson("/api/v1/auth/register",
                    Map.of("name", "Racer", "email", "race@example.com", "password", PASSWORD), null)).statusCode());
        }
        List<Integer> statuses = race(tasks);
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(19);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'race@example.com'", Integer.class))
                .isEqualTo(1);
    }
}
