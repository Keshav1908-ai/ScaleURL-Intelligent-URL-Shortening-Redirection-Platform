package com.scaleurl.service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.dto.request.AdminUpdateUserRequest;
import com.scaleurl.dto.response.AdminResponses.AdminUrl;
import com.scaleurl.dto.response.AdminResponses.AdminUser;
import com.scaleurl.dto.response.AdminResponses.AuditEntry;
import com.scaleurl.dto.response.AdminResponses.CacheStats;
import com.scaleurl.dto.response.AdminResponses.ClickPipelineStats;
import com.scaleurl.dto.response.AdminResponses.ComponentHealth;
import com.scaleurl.dto.response.AdminResponses.JvmStats;
import com.scaleurl.dto.response.AdminResponses.Overview;
import com.scaleurl.dto.response.AdminResponses.PolicyStats;
import com.scaleurl.dto.response.AdminResponses.RateLimitStats;
import com.scaleurl.dto.response.AdminResponses.SystemHealth;
import com.scaleurl.dto.response.PageResponse;
import com.scaleurl.entity.LinkStatus;
import com.scaleurl.entity.Role;
import com.scaleurl.entity.Url;
import com.scaleurl.entity.User;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.repository.AnalyticsQueryRepository;
import com.scaleurl.repository.AnalyticsQueryRepository.Granularity;
import com.scaleurl.repository.AnalyticsQueryRepository.Scope;
import com.scaleurl.repository.AuditLogRepository;
import com.scaleurl.repository.RefreshTokenRepository;
import com.scaleurl.repository.UrlJdbcRepository;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.repository.UserRepository;
import com.scaleurl.security.AuthUser;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

@Service
public class AdminService {

    private final UserRepository users;
    private final UrlRepository urls;
    private final UrlJdbcRepository urlJdbc;
    private final RefreshTokenRepository refreshTokens;
    private final AuditLogRepository auditLogs;
    private final AnalyticsQueryRepository analytics;
    private final AnalyticsService analyticsService;
    private final UrlService urlService;
    private final TokenService tokenService;
    private final CacheService cacheService;
    private final RateLimitService rateLimitService;
    private final ClickTrackingService clickTrackingService;
    private final AuditService auditService;
    private final LinkMapper mapper;
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public AdminService(UserRepository users, UrlRepository urls, UrlJdbcRepository urlJdbc,
                        RefreshTokenRepository refreshTokens, AuditLogRepository auditLogs,
                        AnalyticsQueryRepository analytics, AnalyticsService analyticsService, UrlService urlService,
                        TokenService tokenService, CacheService cacheService, RateLimitService rateLimitService,
                        ClickTrackingService clickTrackingService, AuditService auditService, LinkMapper mapper,
                        JdbcTemplate jdbc, StringRedisTemplate redis, MeterRegistry meterRegistry, Clock clock) {
        this.users = users;
        this.urls = urls;
        this.urlJdbc = urlJdbc;
        this.refreshTokens = refreshTokens;
        this.auditLogs = auditLogs;
        this.analytics = analytics;
        this.analyticsService = analyticsService;
        this.urlService = urlService;
        this.tokenService = tokenService;
        this.cacheService = cacheService;
        this.rateLimitService = rateLimitService;
        this.clickTrackingService = clickTrackingService;
        this.auditService = auditService;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.redis = redis;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        Instant now = clock.instant();
        Instant startOfDay = LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = now.plusMillis(1);
        var counts = urlJdbc.countByStatus(null, now);
        var range = new AnalyticsService.ResolvedRange(
                LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(29).atStartOfDay(ZoneOffset.UTC).toInstant(),
                end, ZoneOffset.UTC, Granularity.DAY);
        return new Overview(
                users.count(),
                users.countByCreatedAtGreaterThanEqual(startOfDay),
                counts.total(), counts.active(), counts.expired(), counts.disabled(),
                urlJdbc.countCreatedBetween(null, startOfDay, end),
                counts.clicks(),
                analytics.totals(Scope.platform(), startOfDay, end).clicks(),
                analytics.totals(Scope.platform(), now.minus(Duration.ofDays(7)), end).clicks(),
                refreshTokens.countActiveSessions(now),
                analyticsService.series(Scope.platform(), range),
                analyticsService.topLinks(null, range, 5));
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUser> users(String search, int page, int size) {
        Page<User> result = users.search(blankToNull(search),
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by(Sort.Direction.DESC, "createdAt")));
        Map<UUID, Long> linkCounts = linkCounts(result.getContent().stream().map(User::getId).toList());
        return PageResponse.of(result, u -> new AdminUser(u.getId(), u.getName(), u.getEmail(), u.getRole().name(),
                u.isEnabled(), u.getCreatedAt(), linkCounts.getOrDefault(u.getId(), 0L)));
    }

    /** One grouped query for the whole page instead of one count per user (no N+1). */
    private Map<UUID, Long> linkCounts(List<UUID> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> counts = new HashMap<>();
        String placeholders = userIds.stream().map(id -> "?").collect(Collectors.joining(","));
        jdbc.query("SELECT user_id, count(*) FROM urls WHERE user_id IN (" + placeholders + ") GROUP BY user_id",
                rs -> {
                    counts.put(rs.getObject(1, UUID.class), rs.getLong(2));
                }, userIds.toArray());
        return counts;
    }

    @Transactional
    public AdminUser updateUser(AuthUser admin, UUID userId, AdminUpdateUserRequest request) {
        if (admin.id().equals(userId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Administrators cannot change their own role or status");
        }
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        StringBuilder changes = new StringBuilder();
        if (request.enabled() != null && request.enabled() != user.isEnabled()) {
            user.setEnabled(request.enabled());
            changes.append("enabled=").append(request.enabled()).append(' ');
            if (!request.enabled()) {
                tokenService.revokeAll(user.getId(), "REVOKED");
            }
        }
        if (request.role() != null && !request.role().equals(user.getRole().name())) {
            user.setRole(Role.valueOf(request.role()));
            changes.append("role=").append(request.role());
        }
        if (!changes.isEmpty()) {
            auditService.record(admin.id(), "ADMIN_USER_UPDATED", "USER", userId, changes.toString().trim());
        }
        long linkCount = linkCounts(List.of(userId)).getOrDefault(userId, 0L);
        return new AdminUser(user.getId(), user.getName(), user.getEmail(), user.getRole().name(), user.isEnabled(),
                user.getCreatedAt(), linkCount);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUrl> urls(String search, LinkStatus status, String sort, String direction, int page,
                                       int size) {
        PageResponse<com.scaleurl.dto.response.UrlResponse> links =
                urlService.list(null, search, status, sort, direction, page, size);
        List<UUID> linkIds = links.items().stream().map(com.scaleurl.dto.response.UrlResponse::id).toList();
        Map<UUID, UUID> ownerByLink = urls.findAllById(linkIds).stream()
                .filter(u -> u.getUserId() != null)
                .collect(Collectors.toMap(Url::getId, Url::getUserId));
        Map<UUID, String> emails = users.findAllByIdIn(ownerByLink.values().stream().distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, User::getEmail));
        List<AdminUrl> items = links.items().stream()
                .map(l -> {
                    UUID owner = ownerByLink.get(l.id());
                    return new AdminUrl(l, owner, owner == null ? null : emails.get(owner));
                })
                .toList();
        return new PageResponse<>(items, links.page(), links.size(), links.totalItems(), links.totalPages(),
                links.hasNext(), links.hasPrevious());
    }

    @Transactional
    public AdminUrl setUrlActive(AuthUser admin, UUID urlId, boolean active) {
        var response = urlService.adminSetActive(urlId, active);
        auditService.record(admin.id(), "ADMIN_LINK_STATUS", "URL", urlId, "active=" + active);
        Url url = urls.findById(urlId).orElseThrow();
        String email = url.getUserId() == null ? null
                : users.findById(url.getUserId()).map(User::getEmail).orElse(null);
        return new AdminUrl(response, url.getUserId(), email);
    }

    @Transactional
    public void deleteUrl(AuthUser admin, UUID urlId) {
        urlService.adminDelete(urlId);
        auditService.record(admin.id(), "ADMIN_LINK_DELETED", "URL", urlId, null);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditEntry> auditLog(int page, int size) {
        return PageResponse.of(auditLogs.findAllByOrderByCreatedAtDesc(
                        PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))),
                a -> new AuditEntry(a.getId(), a.getActorId(), a.getAction(), a.getTargetType(), a.getTargetId(),
                        a.getDetails(), a.getCreatedAt()));
    }

    public SystemHealth systemHealth() {
        ComponentHealth database = probe(() -> {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return "PostgreSQL reachable";
        });
        ComponentHealth redisHealth = probe(() -> {
            String pong = redis.execute((RedisCallback<String>) c -> c.ping());
            return "Redis replied " + pong;
        });

        CacheService.Stats cache = cacheService.stats();
        long lookups = cache.hits() + cache.misses() + cache.negativeHits();
        Double hitRatio = lookups == 0 ? null : (cache.hits() + cache.negativeHits()) * 1.0 / lookups;

        Map<String, Map<String, Long>> byDay = rateLimitService.violationsByDay(7);
        String today = LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString();
        Map<String, Long> todayCounts = byDay.getOrDefault(today, Map.of());
        Map<String, PolicyStats> policies = new LinkedHashMap<>();
        rateLimitService.policies().forEach((name, policy) -> policies.put(name, new PolicyStats(policy.limit(),
                policy.window().toSeconds(), todayCounts.getOrDefault(name, 0L))));
        Map<String, Long> blockedPerDay = byDay.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                e -> e.getValue().values().stream().mapToLong(Long::longValue).sum(), (a, b) -> a, LinkedHashMap::new));

        ClickTrackingService.Stats clicks = clickTrackingService.stats();
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        JvmStats jvm = new JvmStats(memory.getHeapMemoryUsage().getUsed(), memory.getHeapMemoryUsage().getMax(),
                Runtime.getRuntime().availableProcessors(), ManagementFactory.getThreadMXBean().getThreadCount(),
                ManagementFactory.getRuntimeMXBean().getUptime() / 1000);

        String status = "UP".equals(database.status())
                ? ("UP".equals(redisHealth.status()) ? "UP" : "DEGRADED")
                : "DOWN";
        return new SystemHealth(status, clock.instant(), database, redisHealth,
                new CacheStats(cache.hits(), cache.misses(), cache.negativeHits(), cache.errors(), hitRatio,
                        cache.available()),
                new RateLimitStats(policies, blockedPerDay, todayCounts.values().stream().mapToLong(Long::longValue).sum()),
                new ClickPipelineStats(clicks.queued(), clicks.recorded(), clicks.dropped(), clicks.deduplicated(),
                        clicks.failed()),
                jvm,
                httpStats());
    }

    private Map<String, Object> httpStats() {
        Map<String, Object> result = new LinkedHashMap<>();
        Timer redirects = meterRegistry.find("http.server.requests").tag("uri", "/{code}").timer();
        long totalRequests = meterRegistry.find("http.server.requests").timers().stream()
                .mapToLong(Timer::count).sum();
        result.put("totalRequests", totalRequests);
        if (redirects != null) {
            result.put("redirectCount", redirects.count());
            result.put("redirectMeanMs", round(redirects.mean(java.util.concurrent.TimeUnit.MILLISECONDS)));
            result.put("redirectMaxMs", round(redirects.max(java.util.concurrent.TimeUnit.MILLISECONDS)));
        }
        long serverErrors = meterRegistry.find("http.server.requests").timers().stream()
                .filter(t -> "SERVER_ERROR".equals(t.getId().getTag("outcome"))).mapToLong(Timer::count).sum();
        result.put("serverErrors", serverErrors);
        return result;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static ComponentHealth probe(java.util.function.Supplier<String> check) {
        long start = System.nanoTime();
        try {
            String detail = check.get();
            return new ComponentHealth("UP", (System.nanoTime() - start) / 1_000_000, detail);
        } catch (RuntimeException e) {
            return new ComponentHealth("DOWN", (System.nanoTime() - start) / 1_000_000, e.getClass().getSimpleName());
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
