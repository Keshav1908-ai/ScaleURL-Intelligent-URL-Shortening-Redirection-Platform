package com.scaleurl.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.response.AnalyticsResponses.ActivityItem;
import com.scaleurl.dto.response.AnalyticsResponses.Breakdown;
import com.scaleurl.dto.response.AnalyticsResponses.BreakdownItem;
import com.scaleurl.dto.response.AnalyticsResponses.LinkAnalytics;
import com.scaleurl.dto.response.AnalyticsResponses.Overview;
import com.scaleurl.dto.response.AnalyticsResponses.Range;
import com.scaleurl.dto.response.AnalyticsResponses.RecentClick;
import com.scaleurl.dto.response.AnalyticsResponses.SeriesPoint;
import com.scaleurl.dto.response.AnalyticsResponses.TimeSeries;
import com.scaleurl.dto.response.AnalyticsResponses.TopLink;
import com.scaleurl.dto.response.AnalyticsResponses.Trend;
import com.scaleurl.dto.response.UrlResponse;
import com.scaleurl.entity.LinkStatus;
import com.scaleurl.entity.Url;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.AnalyticsQueryRepository;
import com.scaleurl.repository.AnalyticsQueryRepository.Dimension;
import com.scaleurl.repository.AnalyticsQueryRepository.Granularity;
import com.scaleurl.repository.AnalyticsQueryRepository.Scope;
import com.scaleurl.repository.AnalyticsQueryRepository.Totals;
import com.scaleurl.repository.UrlJdbcRepository;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.security.AuthUser;

/**
 * Read-side analytics. Every figure is computed from recorded click events;
 * nothing is estimated or synthesised except "unique visitors", which is
 * explicitly an estimate (distinct privacy-preserving visitor hashes).
 */
@Service
@Transactional(readOnly = true)
public class AnalyticsService {

    private static final int MAX_BUCKETS = 1000;
    private static final int BREAKDOWN_LIMIT = 10;

    /** Inputs from query parameters; any may be null. */
    public record RangeQuery(Instant from, Instant to, String period, String timeZone, String granularity) {
    }

    public record ResolvedRange(Instant from, Instant to, ZoneId zone, Granularity granularity) {
        Range toDto() {
            return new Range(from, to, zone.getId(), granularity.name().toLowerCase(Locale.ROOT));
        }

        double days() {
            return Math.max(1.0, Duration.between(from, to).toMillis() / 86_400_000.0);
        }
    }

    private final AnalyticsQueryRepository analytics;
    private final UrlJdbcRepository urlJdbc;
    private final UrlRepository urlRepository;
    private final LinkMapper mapper;
    private final Duration maxRange;
    private final Clock clock;

    public AnalyticsService(AnalyticsQueryRepository analytics, UrlJdbcRepository urlJdbc, UrlRepository urlRepository,
                            LinkMapper mapper, AppProperties properties, Clock clock) {
        this.analytics = analytics;
        this.urlJdbc = urlJdbc;
        this.urlRepository = urlRepository;
        this.mapper = mapper;
        this.maxRange = properties.analytics().maxRange();
        this.clock = clock;
    }

    // ------------------------------------------------------------ range logic

    public ResolvedRange resolve(RangeQuery query) {
        ZoneId zone = zone(query.timeZone());
        Instant now = clock.instant();
        Instant from;
        Instant to;
        if (query.from() != null || query.to() != null) {
            if (query.from() == null || query.to() == null) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "Both 'from' and 'to' are required for a custom range");
            }
            from = query.from();
            to = query.to();
            if (!to.isAfter(from)) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "'to' must be after 'from'");
            }
        } else {
            to = now;
            from = switch (query.period() == null ? "30d" : query.period()) {
                case "24h" -> now.minus(Duration.ofHours(24));
                case "7d" -> startOfDay(now, zone, 6);
                case "30d" -> startOfDay(now, zone, 29);
                case "90d" -> startOfDay(now, zone, 89);
                case "12m", "365d" -> startOfDay(now, zone, 364);
                default -> throw new ApiException(ErrorCode.INVALID_REQUEST,
                        "period must be one of 24h, 7d, 30d, 90d, 12m");
            };
        }
        if (Duration.between(from, to).compareTo(maxRange) > 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST,
                    "Date ranges can span at most " + maxRange.toDays() + " days");
        }
        Granularity granularity = granularity(query.granularity(), Duration.between(from, to));
        return new ResolvedRange(from, to, zone, granularity);
    }

    private static Instant startOfDay(Instant now, ZoneId zone, int daysBack) {
        return LocalDate.ofInstant(now, zone).minusDays(daysBack).atStartOfDay(zone).toInstant();
    }

    private static ZoneId zone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.of("UTC");
        }
        // Only region ids (e.g. "Asia/Kolkata"): raw offsets such as "+05:30"
        // mean the opposite sign in PostgreSQL's POSIX interpretation.
        if (!ZoneId.getAvailableZoneIds().contains(timeZone)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "Unknown time zone: " + timeZone);
        }
        return ZoneId.of(timeZone);
    }

    private static Granularity granularity(String requested, Duration span) {
        Granularity granularity;
        if (requested == null || requested.isBlank() || requested.equalsIgnoreCase("auto")) {
            if (span.compareTo(Duration.ofDays(2)) <= 0) {
                granularity = Granularity.HOUR;
            } else if (span.compareTo(Duration.ofDays(120)) <= 0) {
                granularity = Granularity.DAY;
            } else {
                granularity = Granularity.WEEK;
            }
        } else {
            try {
                granularity = Granularity.valueOf(requested.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "granularity must be hour, day, week or month");
            }
        }
        long buckets = switch (granularity) {
            case HOUR -> span.toHours();
            case DAY -> span.toDays();
            case WEEK -> span.toDays() / 7;
            case MONTH -> span.toDays() / 28;
        };
        if (buckets > MAX_BUCKETS) {
            throw new ApiException(ErrorCode.INVALID_REQUEST,
                    "Too many data points for this granularity; choose a larger interval");
        }
        return granularity;
    }

    // -------------------------------------------------------------- user-wide

    public Overview overview(AuthUser user, RangeQuery query) {
        ResolvedRange range = resolve(query);
        Scope scope = Scope.user(user.id());
        Instant now = clock.instant();
        Duration span = Duration.between(range.from(), range.to());
        Instant previousFrom = range.from().minus(span);

        UrlJdbcRepository.LinkCounts counts = urlJdbc.countByStatus(user.id(), now);
        Totals current = analytics.totals(scope, range.from(), range.to());
        Totals previous = analytics.totals(scope, previousFrom, range.from());
        long createdNow = urlJdbc.countCreatedBetween(user.id(), range.from(), range.to());
        long createdBefore = urlJdbc.countCreatedBetween(user.id(), previousFrom, range.from());
        long today = analytics.totals(scope, startOfDay(now, range.zone(), 0), now.plusMillis(1)).clicks();

        return new Overview(range.toDto(), counts.total(), counts.active(), counts.expired(), counts.disabled(),
                counts.clicks(),
                Trend.of(current.clicks(), previous.clicks()),
                Trend.of(current.uniqueVisitors(), previous.uniqueVisitors()),
                Trend.of(createdNow, createdBefore),
                today,
                round(current.clicks() / range.days()));
    }

    public TimeSeries traffic(AuthUser user, UUID urlId, RangeQuery query) {
        ResolvedRange range = resolve(query);
        Scope scope = scopeFor(user, urlId);
        List<SeriesPoint> points = series(scope, range);
        return new TimeSeries(range.toDto(), points, points.stream().mapToLong(SeriesPoint::clicks).sum());
    }

    public Breakdown breakdown(AuthUser user, UUID urlId, Dimension dimension, RangeQuery query) {
        ResolvedRange range = resolve(query);
        Scope scope = scopeFor(user, urlId);
        long total = analytics.totals(scope, range.from(), range.to()).clicks();
        return new Breakdown(range.toDto(), dimension.name().toLowerCase(Locale.ROOT),
                breakdownItems(scope, range, dimension, total), total);
    }

    public List<TopLink> topLinks(AuthUser user, RangeQuery query, int limit) {
        ResolvedRange range = resolve(query);
        return topLinks(user.id(), range, Math.min(20, Math.max(1, limit)));
    }

    public List<TopLink> topLinks(UUID userIdOrNull, ResolvedRange range, int limit) {
        Instant now = clock.instant();
        return analytics.topLinks(userIdOrNull, range.from(), range.to(), limit).stream()
                .map(row -> new TopLink(row.id(), row.shortCode(), mapper.shortUrl(row.shortCode()), row.title(),
                        row.originalUrl(), LinkStatus.of(row.active(), row.expiresAt(), now).name(), row.createdAt(),
                        row.totalClicks(), row.rangeClicks()))
                .toList();
    }

    /** Latest link creations and visits, newest first. */
    public List<ActivityItem> activity(AuthUser user, int limit) {
        int capped = Math.min(30, Math.max(1, limit));
        List<ActivityItem> items = new ArrayList<>();
        for (Url url : urlRepository.findTop8ByUserIdOrderByCreatedAtDesc(user.id())) {
            items.add(new ActivityItem("LINK_CREATED", url.getCreatedAt(), url.getId(), url.getShortCode(),
                    url.getTitle(), url.getOriginalUrl()));
        }
        for (RecentClick click : recentClicks(Scope.user(user.id()), capped)) {
            String detail = String.join(" · ", nonNull(click.deviceType(), click.browser(),
                    click.country(), click.referrer() == null ? "Direct" : click.referrer()));
            items.add(new ActivityItem("CLICK", click.clickedAt(), click.linkId(), click.shortCode(), click.title(),
                    detail));
        }
        return items.stream()
                .sorted(Comparator.comparing(ActivityItem::occurredAt).reversed())
                .limit(capped)
                .toList();
    }

    // -------------------------------------------------------------- per link

    public LinkAnalytics linkAnalytics(AuthUser user, UUID urlId, RangeQuery query) {
        Url url = urlRepository.findByIdAndUserId(urlId, user.id())
                .orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_FOUND, "Link not found"));
        ResolvedRange range = resolve(query);
        Scope scope = Scope.url(urlId);
        Instant now = clock.instant();
        Totals totals = analytics.totals(scope, range.from(), range.to());
        long today = analytics.totals(scope, startOfDay(now, range.zone(), 0), now.plusMillis(1)).clicks();
        UrlResponse link = mapper.toResponse(url);
        return new LinkAnalytics(
                link,
                range.toDto(),
                totals.clicks(),
                totals.uniqueVisitors(),
                today,
                round(totals.clicks() / range.days()),
                series(scope, range),
                breakdownItems(scope, range, Dimension.DEVICE, totals.clicks()),
                breakdownItems(scope, range, Dimension.BROWSER, totals.clicks()),
                breakdownItems(scope, range, Dimension.OPERATING_SYSTEM, totals.clicks()),
                breakdownItems(scope, range, Dimension.COUNTRY, totals.clicks()),
                breakdownItems(scope, range, Dimension.REFERRER, totals.clicks()),
                recentClicks(scope, 15));
    }

    // ---------------------------------------------------------------- shared

    public List<SeriesPoint> series(Scope scope, ResolvedRange range) {
        return analytics.series(scope, range.from(), range.to(), range.granularity(), range.zone().getId()).stream()
                .map(p -> new SeriesPoint(p.bucket(), p.clicks(), p.uniqueVisitors()))
                .toList();
    }

    private List<BreakdownItem> breakdownItems(Scope scope, ResolvedRange range, Dimension dimension, long total) {
        return analytics.breakdown(scope, range.from(), range.to(), dimension, BREAKDOWN_LIMIT).stream()
                .map(row -> new BreakdownItem(row.label(), row.clicks(), row.uniqueVisitors(),
                        total == 0 ? 0 : round(row.clicks() * 100.0 / total)))
                .toList();
    }

    private List<RecentClick> recentClicks(Scope scope, int limit) {
        return analytics.recentClicks(scope, limit).stream()
                .map(r -> new RecentClick(r.clickedAt(), r.urlId(), r.shortCode(), r.title(), r.country(),
                        r.deviceType(), r.browser(), r.operatingSystem(), r.referrer()))
                .toList();
    }

    private Scope scopeFor(AuthUser user, UUID urlId) {
        if (urlId == null) {
            return Scope.user(user.id());
        }
        urlRepository.findByIdAndUserId(urlId, user.id())
                .orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_FOUND, "Link not found"));
        return Scope.url(urlId);
    }

    private static List<String> nonNull(String... values) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                result.add(value);
            }
        }
        return result;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
