package com.scaleurl.service;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisStringCommands.SetOption;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.stereotype.Service;

import com.scaleurl.config.AppProperties;
import com.scaleurl.repository.ClickEventBatchWriter;
import com.scaleurl.repository.ClickEventBatchWriter.ClickRow;
import com.scaleurl.util.ReferrerParser;
import com.scaleurl.util.UserAgentParser;
import com.scaleurl.util.UserAgentParser.ParsedUserAgent;
import com.scaleurl.util.Uuids;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Asynchronous click ingestion.
 *
 * <p>The redirect thread only captures a few header strings and offers them to
 * a bounded in-memory queue (non-blocking, O(1)). A small pool of background workers
 * (CLICK_WRITER_THREADS) drains the queue in batches, de-duplicates rapid repeat clicks via Redis
 * SET NX, parses user agents and referrers, and writes each batch with one
 * JDBC batch insert plus one atomic counter update per link.
 *
 * <p>Trade-off: events still in memory are lost if the process is killed
 * without a graceful shutdown (a graceful shutdown drains the queue). If the
 * queue is full, events are dropped and counted rather than slowing redirects.
 */
@Service
public class ClickTrackingService {

    private static final Logger log = LoggerFactory.getLogger(ClickTrackingService.class);

    /** What the request thread captures; everything expensive happens later. */
    public record RawClick(UUID urlId, Instant clickedAt, String ip, String userAgent, String referer,
                           String countryHeader) {
    }

    private final BlockingQueue<RawClick> queue;
    private final ClickEventBatchWriter writer;
    private final VisitorHasher visitorHasher;
    private final StringRedisTemplate redis;
    private final RedisAvailability availability;
    private final AppProperties.Analytics config;
    private final String keyPrefix;
    private final String selfHost;
    private final Clock clock;

    private final AtomicLong enqueued = new AtomicLong();
    private final AtomicLong recorded = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong deduplicated = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    private volatile boolean running = true;
    private final List<Thread> workers = new ArrayList<>();

    public ClickTrackingService(ClickEventBatchWriter writer, VisitorHasher visitorHasher, StringRedisTemplate redis,
                                AppProperties properties, Clock clock, MeterRegistry meterRegistry,
                                RedisAvailability availability) {
        this.writer = writer;
        this.availability = availability;
        this.visitorHasher = visitorHasher;
        this.redis = redis;
        this.config = properties.analytics();
        this.keyPrefix = properties.cache().keyPrefix();
        this.selfHost = URI.create(properties.publicBaseUrl()).getHost();
        this.clock = clock;
        this.queue = new ArrayBlockingQueue<>(config.queueCapacity());
        Gauge.builder("scaleurl.clicks.queue.size", queue, BlockingQueue::size).register(meterRegistry);
        Gauge.builder("scaleurl.clicks.recorded", recorded, AtomicLong::get).register(meterRegistry);
        Gauge.builder("scaleurl.clicks.dropped", dropped, AtomicLong::get).register(meterRegistry);
    }

    /**
     * Several workers drain the same queue. Their batches touch disjoint click rows and update
     * link counters with atomic increments in a fixed (sorted) order, so they cannot deadlock or
     * lose counts.
     */
    @PostConstruct
    void start() {
        for (int i = 0; i < config.writerThreads(); i++) {
            workers.add(Thread.ofPlatform().name("click-ingest-" + i).daemon(true).start(this::runLoop));
        }
    }

    /** Called on the redirect path. Never blocks. */
    public void track(UUID urlId, String ip, String userAgent, String referer, String countryHeader) {
        RawClick click = new RawClick(urlId, clock.instant(), ip, truncate(userAgent, 512), truncate(referer, 1024),
                countryHeader);
        if (queue.offer(click)) {
            enqueued.incrementAndGet();
        } else if (dropped.getAndIncrement() % 1000 == 0) {
            log.warn("Click queue full (capacity {}); dropping click events", config.queueCapacity());
        }
    }

    private void runLoop() {
        List<RawClick> batch = new ArrayList<>(config.batchSize());
        while (running || !queue.isEmpty()) {
            try {
                RawClick first = queue.poll(config.flushInterval().toMillis(), TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.add(first);
                queue.drainTo(batch, config.batchSize() - 1);
                process(batch);
            } catch (InterruptedException e) {
                // Interrupted by shutdown(): fall through to the final drain below
                // (the interrupt flag stays cleared so JDBC calls still work).
                if (!running) {
                    break;
                }
            } catch (RuntimeException e) {
                log.error("Unexpected error in click ingestion worker", e);
            } finally {
                batch.clear();
            }
        }
        // Graceful shutdown: persist whatever is still queued.
        while (!queue.isEmpty()) {
            queue.drainTo(batch, config.batchSize());
            if (batch.isEmpty()) {
                break; // another worker took the rest
            }
            try {
                process(batch);
            } catch (RuntimeException e) {
                log.error("Failed to flush click events during shutdown", e);
            }
            batch.clear();
        }
    }

    private void process(List<RawClick> batch) {
        List<ClickRow> rows = new ArrayList<>(batch.size());
        List<String> hashes = new ArrayList<>(batch.size());
        for (RawClick click : batch) {
            hashes.add(visitorHasher.hash(click.ip(), click.userAgent()));
        }
        boolean[] firstInWindow = deduplicate(batch, hashes);
        for (int i = 0; i < batch.size(); i++) {
            if (!firstInWindow[i]) {
                deduplicated.incrementAndGet();
                continue;
            }
            RawClick click = batch.get(i);
            ParsedUserAgent ua = UserAgentParser.parse(click.userAgent());
            rows.add(new ClickRow(Uuids.v7(), click.urlId(), click.clickedAt(), country(click.countryHeader()),
                    ua.deviceType(), ua.browser(), ua.operatingSystem(),
                    ReferrerParser.toHost(click.referer(), selfHost), hashes.get(i)));
        }
        if (rows.isEmpty()) {
            return;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                writer.write(rows);
                recorded.addAndGet(rows.size());
                return;
            } catch (RuntimeException e) {
                if (attempt >= 2) {
                    failed.addAndGet(rows.size());
                    log.error("Failed to persist {} click events: {}", rows.size(), e.getMessage());
                    return;
                }
                sleepQuietly(250);
            }
        }
    }

    /**
     * Marks repeat clicks by the same visitor on the same link within the
     * de-duplication window (double clicks, link-preview prefetches). One
     * pipelined round trip per batch. If Redis is down, nothing is dropped.
     */
    private boolean[] deduplicate(List<RawClick> batch, List<String> hashes) {
        boolean[] keep = new boolean[batch.size()];
        java.util.Arrays.fill(keep, true);
        if (config.dedupeWindow().isZero() || !availability.isAvailable()) {
            return keep;
        }
        try {
            Expiration expiration = Expiration.from(config.dedupeWindow());
            List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
                for (int i = 0; i < batch.size(); i++) {
                    byte[] key = (keyPrefix + ":click:" + batch.get(i).urlId() + ":" + hashes.get(i))
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    connection.stringCommands().set(key, new byte[]{'1'}, expiration, SetOption.ifAbsent());
                }
                return null;
            });
            for (int i = 0; i < results.size() && i < keep.length; i++) {
                keep[i] = Boolean.TRUE.equals(results.get(i));
            }
        } catch (RuntimeException e) {
            availability.recordFailure("click de-duplication", e);
            java.util.Arrays.fill(keep, true);
        }
        return keep;
    }

    private String country(String header) {
        if (!config.trustCountryHeader() || header == null) {
            return null;
        }
        String code = header.strip().toUpperCase(Locale.ROOT);
        // CDNs use XX (unknown) and T1 (Tor) as pseudo-countries.
        if (code.length() != 2 || !Character.isLetter(code.charAt(0)) || !Character.isLetter(code.charAt(1))
                || code.equals("XX") || code.equals("T1")) {
            return null;
        }
        return code;
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        running = false;
        workers.forEach(Thread::interrupt);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        for (Thread w : workers) {
            w.join(Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
        }
        if (!queue.isEmpty()) {
            log.warn("{} click events were not persisted at shutdown", queue.size());
        }
    }

    public record Stats(long queued, long enqueued, long recorded, long dropped, long deduplicated, long failed) {
    }

    public Stats stats() {
        return new Stats(queue.size(), enqueued.get(), recorded.get(), dropped.get(), deduplicated.get(), failed.get());
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
