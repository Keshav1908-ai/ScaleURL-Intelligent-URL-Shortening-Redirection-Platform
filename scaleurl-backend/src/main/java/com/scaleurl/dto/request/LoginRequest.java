package com.scaleurl.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "Email is required") @Size(max = 254) String email,
        @NotBlank(message = "Password is required") @Size(max = 200) String password,
        boolean rememberMe) {

    @Override
    public String toString() {
        return "LoginRequest[email=<redacted>, password=<redacted>, rememberMe=" + rememberMe + "]";
    }
}
