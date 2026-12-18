package com.scaleurl.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.dto.response.PublicResponses.ClientConfig;
import com.scaleurl.dto.response.PublicResponses.PlatformStats;
import com.scaleurl.service.PublicStatsService;

/** Unauthenticated endpoints used by the landing page and client-side validation. */
@RestController
@RequestMapping("/api/v1/public")
public class PublicController {

    private final PublicStatsService statsService;
    private final AppProperties properties;

    public PublicController(PublicStatsService statsService, AppProperties properties) {
        this.statsService = statsService;
        this.properties = properties;
    }

    @GetMapping("/stats")
    public ApiResponse<PlatformStats> stats() {
        return ApiResponse.ok(statsService.stats());
    }

    /** Lets the frontend apply exactly the server's alias and URL rules. */
    @GetMapping("/config")
    public ApiResponse<ClientConfig> config() {
        String base = properties.publicBaseUrl();
        return ApiResponse.ok(new ClientConfig(
                base.endsWith("/") ? base.substring(0, base.length() - 1) : base,
                properties.alias().minLength(),
                properties.alias().maxLength(),
                List.copyOf(properties.alias().reservedSet()),
                properties.guest().enabled(),
                properties.guest().maxExpiry().toDays(),
                properties.url().maxLength(),
                properties.shortCode().defaultLength(),
                properties.shortCode().minLength(),
                properties.shortCode().maxLength()));
    }
}
