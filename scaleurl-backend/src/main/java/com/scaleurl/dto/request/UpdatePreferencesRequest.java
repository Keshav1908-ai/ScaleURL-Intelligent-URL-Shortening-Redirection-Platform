package com.scaleurl.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdatePreferencesRequest(
        @NotNull @Pattern(regexp = "light|dark|system", message = "Theme must be light, dark or system")
        String theme,
        @Min(value = 1, message = "Default expiry must be at least 1 day")
        @Max(value = 3650, message = "Default expiry can be at most 3650 days")
        Integer defaultExpiryDays,
        @NotNull @Min(value = 5, message = "Short codes must be at least 5 characters")
        @Max(value = 12, message = "Short codes can be at most 12 characters")
        Integer shortCodeLength) {
}
