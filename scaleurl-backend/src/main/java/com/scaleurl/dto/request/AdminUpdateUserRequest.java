package com.scaleurl.dto.request;

import jakarta.validation.constraints.Pattern;

/** Both fields optional; only provided values are changed. */
public record AdminUpdateUserRequest(
        Boolean enabled,
        @Pattern(regexp = "USER|ADMIN", message = "Role must be USER or ADMIN") String role) {
}
