package com.scaleurl.perf;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Closed-loop HTTP load generator for a running ScaleURL instance. Not a unit test: it is
 * excluded from Surefire and run by hand against a started server.
 *
 * <pre>
 *   ./mvnw test-compile exec:java -Dexec.classpathScope=test \
 *       -Dexec.mainClass=com.scaleurl.perf.LoadTest \
 *       -Dexec.args="http://localhost:8080 15 32,64,128 redis"
 * </pre>
 *
 * Arguments: base URL, seconds per step, comma-separated concurrency levels, and a label
 * for the report. Each worker is a virtual thread issuing requests back to back.
 * The target needs rate limits raised (RATE_LIMIT_REDIRECT etc.) or every step measures 429s.
 *
 * Scenarios:
 *  1. redirect: GET /{code} over 200 links, each request with a unique User-Agent so that
 *     every redirect is a distinct visitor and must be recorded (no de-duplication).
 *  2. create: authenticated POST /api/v1/urls with generated codes.
 *  3. accuracy: after the redirect steps, waits for the click queue to drain and compares
 *     the links' click counts with the number of 302 responses the generator saw.
 */
public final class LoadTest {

    private static final Pattern TOKEN = Pattern.compile("\"accessToken\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern SHORT_CODE = Pattern.compile("\"shortCode\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-f-]{36})\"");
    private static final Pattern CLICK_COUNT = Pattern.compile("\"clickCount\"\\s*:\\s*(\\d+)");

    private final String base;
    private final HttpClient http;

    private LoadTest(String base) {
        this.base = base.replaceAll("/$", "");
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://localhost:8080";
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 15;
        int[] levels = Arrays.stream((args.length > 2 ? args[2] : "16,64,128").split(","))
                .mapToInt(Integer::parseInt).toArray();
        String label = args.length > 3 ? args[3] : "run";
        new LoadTest(base).run(seconds, levels, label);
    }

    private void run(int seconds, int[] levels, String label) throws Exception {
        StringBuilder report = new StringBuilder();
        report.append("## ").append(label).append("\n\n")
                .append("Target `").append(base).append("`, ").append(seconds).append(" s per step, ")
                .append(Runtime.getRuntime().availableProcessors()).append(" logical CPUs, started ")
                .append(Instant.now()).append("\n\n");

        String email = "perf-" + Long.toString(System.nanoTime(), 36) + "@example.com";
        String token = register(email);
        List<String[]> links = createLinks(token, 200);
        System.out.printf("Prepared %d links for %s%n", links.size(), email);

        // Warm-up: JIT, connection pool, cache.
        long warmup302 = step("warm-up", 32, 5, i -> redirect(links, i)).statusCount(302);

        report.append("### Redirects (`GET /{code}`, every request a distinct visitor)\n\n")
                .append(Result.HEADER);
        long redirects302 = 0;
        for (int c : levels) {
            Result r = step("redirect c=" + c, c, seconds, i -> redirect(links, i));
            redirects302 += r.statusCount(302);
            report.append(r.row(c));
        }

        report.append("\n### Link creation (`POST /api/v1/urls`, authenticated, generated codes)\n\n")
                .append(Result.HEADER);
        for (int c : new int[] {8, 32}) {
            Result r = step("create c=" + c, c, Math.max(5, seconds / 2), i -> create(token, i));
            report.append(r.row(c));
        }

        report.append("\n### Click accuracy\n\n").append(accuracy(token, links, warmup302 + redirects302));

        System.out.println();
        System.out.println(report);
        Path out = Path.of("target", "perf-" + label + ".md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report.toString());
        System.out.println("Report written to " + out.toAbsolutePath());
        System.exit(0);
    }

    // ------------------------------------------------------------------ scenarios

    private final AtomicLong uaCounter = new AtomicLong();

    private int redirect(List<String[]> links, int worker) throws IOException, InterruptedException {
        String code = links.get(ThreadLocalRandom.current().nextInt(links.size()))[1];
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/" + code))
                .header("User-Agent", "Mozilla/5.0 (LoadTest; visitor " + uaCounter.incrementAndGet() + ") Chrome/131.0")
                .timeout(Duration.ofSeconds(10))
                .GET().build();
        return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private int create(String token, int worker) throws IOException, InterruptedException {
        String body = "{\"originalUrl\":\"https://example.com/perf/" + worker + "/" + System.nanoTime() + "\"}";
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/v1/urls"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String accuracy(String token, List<String[]> links, long sent) throws Exception {
        // Clicks are recorded asynchronously; poll until the total stops changing.
        long previous = -1;
        long total = 0;
        for (int i = 0; i < 60; i++) {
            total = totalClicks(token, links);
            if (total == previous && total > 0) {
                break;
            }
            previous = total;
            Thread.sleep(1000);
        }
        return String.format(Locale.ROOT,
                "- Redirects answered with 302 (warm-up and measured steps): %,d%n"
                        + "- Clicks recorded on those links once the queue drained: %,d%n"
                        + "- Lost clicks: %,d (%.4f%%)%n",
                sent, total, sent - total, sent == 0 ? 0 : (sent - total) * 100.0 / sent);
    }

    private long totalClicks(String token, List<String[]> links) throws Exception {
        long total = 0;
        for (String[] link : links) {
            total += Long.parseLong(extract(CLICK_COUNT, get("/api/v1/urls/" + link[0], token)));
        }
        return total;
    }

    // ------------------------------------------------------------------ harness

    @FunctionalInterface
    interface Call {
        int apply(int worker) throws Exception;
    }

    private Result step(String name, int concurrency, int seconds, Call call) throws InterruptedException {
        System.out.printf("%-18s running %d s...%n", name, seconds);
        long deadline = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        Map<Integer, LongAdder> statuses = new ConcurrentHashMap<>();
        LongAdder errors = new LongAdder();
        List<long[]> perWorker = new ArrayList<>();
        int[] sizes = new int[concurrency];
        CountDownLatch done = new CountDownLatch(concurrency);
        long started = System.nanoTime();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int w = 0; w < concurrency; w++) {
                long[] buf = new long[1 << 16];
                perWorker.add(buf);
                final int worker = w;
                pool.submit(() -> {
                    long[] lat = perWorker.get(worker);
                    int n = 0;
                    try {
                        while (System.nanoTime() < deadline) {
                            long t0 = System.nanoTime();
                            try {
                                int status = call.apply(worker);
                                statuses.computeIfAbsent(status, k -> new LongAdder()).increment();
                            } catch (Exception e) {
                                errors.increment();
                                continue;
                            }
                            if (n == lat.length) {
                                lat = Arrays.copyOf(lat, lat.length * 2);
                                perWorker.set(worker, lat);
                            }
                            lat[n++] = System.nanoTime() - t0;
                        }
                    } finally {
                        sizes[worker] = n;
                        done.countDown();
                    }
                });
            }
            done.await();
        }
        double elapsed = (System.nanoTime() - started) / 1e9;
        int total = Arrays.stream(sizes).sum();
        long[] all = new long[total];
        int pos = 0;
        for (int w = 0; w < concurrency; w++) {
            System.arraycopy(perWorker.get(w), 0, all, pos, sizes[w]);
            pos += sizes[w];
        }
        Arrays.sort(all);
        Result r = new Result(all, elapsed, statuses, errors.sum());
        System.out.printf("%-18s %s%n", name, r.summary());
        return r;
    }

    record Result(long[] sortedNanos, double seconds, Map<Integer, LongAdder> statuses, long errors) {
        static final String HEADER = "| Concurrency | Requests | Throughput (req/s) | p50 ms | p90 ms | p99 ms | max ms | Status codes | Errors |\n"
                + "|---:|---:|---:|---:|---:|---:|---:|---|---:|\n";

        double pct(double p) {
            if (sortedNanos.length == 0) {
                return 0;
            }
            int idx = (int) Math.min(sortedNanos.length - 1, Math.ceil(p / 100.0 * sortedNanos.length) - 1);
            return sortedNanos[Math.max(0, idx)] / 1e6;
        }

        long statusCount(int code) {
            LongAdder a = statuses.get(code);
            return a == null ? 0 : a.sum();
        }

        String codes() {
            return statuses.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(e -> e.getKey() + ": " + String.format(Locale.ROOT, "%,d", e.getValue().sum()))
                    .reduce((a, b) -> a + ", " + b).orElse("–");
        }

        String summary() {
            return String.format(Locale.ROOT, "%,d req in %.1fs = %,.0f req/s, p50 %.2f ms, p99 %.2f ms, max %.1f ms, [%s], errors %d",
                    sortedNanos.length, seconds, sortedNanos.length / seconds, pct(50), pct(99),
                    sortedNanos.length == 0 ? 0 : sortedNanos[sortedNanos.length - 1] / 1e6, codes(), errors);
        }

        String row(int concurrency) {
            return String.format(Locale.ROOT, "| %d | %,d | %,.0f | %.2f | %.2f | %.2f | %.1f | %s | %d |%n",
                    concurrency, sortedNanos.length, sortedNanos.length / seconds, pct(50), pct(90), pct(99),
                    sortedNanos.length == 0 ? 0 : sortedNanos[sortedNanos.length - 1] / 1e6, codes(), errors);
        }
    }

    // ------------------------------------------------------------------ setup helpers

    private String register(String email) throws Exception {
        String body = "{\"name\":\"Perf\",\"email\":\"" + email + "\",\"password\":\"PerfPass2026\"}";
        String json = post("/api/v1/auth/register", body, null, 201);
        return extract(TOKEN, json);
    }

    private List<String[]> createLinks(String token, int count) throws Exception {
        List<String[]> links = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String json = post("/api/v1/urls",
                    "{\"originalUrl\":\"https://example.com/perf/target/" + i + "\"}", token, 201);
            links.add(new String[] {extract(ID, json), extract(SHORT_CODE, json)});
        }
        return links;
    }

    private String post(String path, String body, String token, int expected) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != expected) {
            throw new IllegalStateException(path + " -> " + res.statusCode() + " " + res.body());
        }
        return res.body();
    }

    private String get(String path, String token) throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IllegalStateException(path + " -> " + res.statusCode() + " " + res.body());
        }
        return res.body();
    }

    private static String extract(Pattern p, String json) {
        Matcher m = p.matcher(json);
        if (!m.find()) {
            throw new IllegalStateException("Pattern " + p + " not found in " + json);
        }
        return m.group(1);
    }
}
