package com.scaleurl.service;

import java.time.Clock;

import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.response.UrlResponse;
import com.scaleurl.entity.Url;

@Component
public class LinkMapper {

    private final String baseUrl;
    private final Clock clock;

    public LinkMapper(AppProperties properties, Clock clock) {
        String base = properties.publicBaseUrl();
        this.baseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.clock = clock;
    }

    public String shortUrl(String shortCode) {
        return baseUrl + "/" + shortCode;
    }

    public UrlResponse toResponse(Url url) {
        return new UrlResponse(
                url.getId(),
                url.getShortCode(),
                shortUrl(url.getShortCode()),
                url.getOriginalUrl(),
                url.getTitle(),
                url.getCustomAlias() != null,
                url.status(clock.instant()).name(),
                url.isActive(),
                url.getExpiresAt(),
                url.getClickCount(),
                url.getLastClickedAt(),
                url.getCreatedAt(),
                url.getUpdatedAt());
    }
}
