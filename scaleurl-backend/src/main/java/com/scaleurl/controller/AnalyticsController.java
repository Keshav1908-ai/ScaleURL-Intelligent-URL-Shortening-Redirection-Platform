package com.scaleurl.controller;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.dto.response.AnalyticsResponses.ActivityItem;
import com.scaleurl.dto.response.AnalyticsResponses.Breakdown;
import com.scaleurl.dto.response.AnalyticsResponses.LinkAnalytics;
import com.scaleurl.dto.response.AnalyticsResponses.Overview;
import com.scaleurl.dto.response.AnalyticsResponses.TimeSeries;
import com.scaleurl.dto.response.AnalyticsResponses.TopLink;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.repository.AnalyticsQueryRepository.Dimension;
import com.scaleurl.security.AuthUser;
import com.scaleurl.service.AnalyticsService;
import com.scaleurl.service.AnalyticsService.RangeQuery;

/**
 * Analytics for the signed-in user's links. Shared query parameters:
 * {@code period} (24h|7d|30d|90d|12m, default 30d) or a custom
 * {@code from}/{@code to} (ISO-8601 instants), {@code tz} (IANA zone, default
 * UTC) and, for time series, {@code granularity} (hour|day|week|month|auto).
 * Endpoints accepting {@code urlId} narrow the result to one link.
 */
@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    public ApiResponse<Overview> overview(@AuthenticationPrincipal AuthUser user,
                                          @RequestParam(required = false) Instant from,
                                          @RequestParam(required = false) Instant to,
                                          @RequestParam(required = false) String period,
                                          @RequestParam(required = false) String tz) {
        return ApiResponse.ok(analyticsService.overview(user, new RangeQuery(from, to, period, tz, null)));
    }

    @GetMapping("/urls/{id}")
    public ApiResponse<LinkAnalytics> link(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
                                           @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to,
                                           @RequestParam(required = false) String period,
                                           @RequestParam(required = false) String tz,
                                           @RequestParam(required = false) String granularity) {
        return ApiResponse.ok(analyticsService.linkAnalytics(user, id,
                new RangeQuery(from, to, period, tz, granularity)));
    }

    @GetMapping("/traffic")
    public ApiResponse<TimeSeries> traffic(@AuthenticationPrincipal AuthUser user,
                                           @RequestParam(required = false) UUID urlId,
                                           @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to,
                                           @RequestParam(required = false) String period,
                                           @RequestParam(required = false) String tz,
                                           @RequestParam(required = false) String granularity) {
        return ApiResponse.ok(analyticsService.traffic(user, urlId,
                new RangeQuery(from, to, period, tz, granularity)));
    }

    @GetMapping("/devices")
    public ApiResponse<Breakdown> devices(@AuthenticationPrincipal AuthUser user,
                                          @RequestParam(required = false) UUID urlId,
                                          @RequestParam(required = false) Instant from,
                                          @RequestParam(required = false) Instant to,
                                          @RequestParam(required = false) String period,
                                          @RequestParam(required = false) String tz) {
        return breakdown(user, urlId, Dimension.DEVICE, new RangeQuery(from, to, period, tz, null));
    }

    @GetMapping("/browsers")
    public ApiResponse<Breakdown> browsers(@AuthenticationPrincipal AuthUser user,
                                           @RequestParam(required = false) UUID urlId,
                                           @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to,
                                           @RequestParam(required = false) String period,
                                           @RequestParam(required = false) String tz) {
        return breakdown(user, urlId, Dimension.BROWSER, new RangeQuery(from, to, period, tz, null));
    }

    @GetMapping("/operating-systems")
    public ApiResponse<Breakdown> operatingSystems(@AuthenticationPrincipal AuthUser user,
                                                   @RequestParam(required = false) UUID urlId,
                                                   @RequestParam(required = false) Instant from,
                                                   @RequestParam(required = false) Instant to,
                                                   @RequestParam(required = false) String period,
                                                   @RequestParam(required = false) String tz) {
        return breakdown(user, urlId, Dimension.OPERATING_SYSTEM, new RangeQuery(from, to, period, tz, null));
    }

    @GetMapping("/referrers")
    public ApiResponse<Breakdown> referrers(@AuthenticationPrincipal AuthUser user,
                                            @RequestParam(required = false) UUID urlId,
                                            @RequestParam(required = false) Instant from,
                                            @RequestParam(required = false) Instant to,
                                            @RequestParam(required = false) String period,
                                            @RequestParam(required = false) String tz) {
        return breakdown(user, urlId, Dimension.REFERRER, new RangeQuery(from, to, period, tz, null));
    }

    @GetMapping("/geography")
    public ApiResponse<Breakdown> geography(@AuthenticationPrincipal AuthUser user,
                                            @RequestParam(required = false) UUID urlId,
                                            @RequestParam(required = false) Instant from,
                                            @RequestParam(required = false) Instant to,
                                            @RequestParam(required = false) String period,
                                            @RequestParam(required = false) String tz) {
        return breakdown(user, urlId, Dimension.COUNTRY, new RangeQuery(from, to, period, tz, null));
    }

    @GetMapping("/top-links")
    public ApiResponse<List<TopLink>> topLinks(@AuthenticationPrincipal AuthUser user,
                                               @RequestParam(required = false) Instant from,
                                               @RequestParam(required = false) Instant to,
                                               @RequestParam(required = false) String period,
                                               @RequestParam(required = false) String tz,
                                               @RequestParam(defaultValue = "5") int limit) {
        return ApiResponse.ok(analyticsService.topLinks(user, new RangeQuery(from, to, period, tz, null), limit));
    }

    @GetMapping("/activity")
    public ApiResponse<List<ActivityItem>> activity(@AuthenticationPrincipal AuthUser user,
                                                    @RequestParam(defaultValue = "10") int limit) {
        return ApiResponse.ok(analyticsService.activity(user, limit));
    }

    private ApiResponse<Breakdown> breakdown(AuthUser user, UUID urlId, Dimension dimension, RangeQuery range) {
        return ApiResponse.ok(analyticsService.breakdown(user, urlId, dimension, range));
    }
}
