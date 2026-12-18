package com.scaleurl.dto.response;

import java.util.List;

public final class PublicResponses {

    private PublicResponses() {
    }

    public record PlatformStats(long totalLinks, long totalRedirects, long totalUsers, long redirectsLast24h) {
    }

    public record ClientConfig(String shortBaseUrl, int aliasMinLength, int aliasMaxLength, List<String> reservedAliases,
                               boolean guestShorteningEnabled, long guestMaxExpiryDays, int urlMaxLength,
                               int defaultCodeLength, int minCodeLength, int maxCodeLength) {
    }
}
