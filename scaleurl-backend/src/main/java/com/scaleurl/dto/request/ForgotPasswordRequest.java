package com.scaleurl.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ForgotPasswordRequest(
        @NotBlank(message = "Email is required")
        @Size(max = 254)
        @Email(regexp = ValidationPatterns.EMAIL, message = "Enter a valid email address")
        String email) {
}
