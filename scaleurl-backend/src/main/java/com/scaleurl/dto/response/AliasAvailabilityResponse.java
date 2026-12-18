package com.scaleurl.dto.response;

public record AliasAvailabilityResponse(String alias, boolean available, String reason) {
}
