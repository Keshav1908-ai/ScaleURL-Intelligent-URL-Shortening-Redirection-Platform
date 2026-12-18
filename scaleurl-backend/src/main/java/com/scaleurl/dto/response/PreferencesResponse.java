package com.scaleurl.dto.response;

public record PreferencesResponse(String theme, Integer defaultExpiryDays, int shortCodeLength) {
}
