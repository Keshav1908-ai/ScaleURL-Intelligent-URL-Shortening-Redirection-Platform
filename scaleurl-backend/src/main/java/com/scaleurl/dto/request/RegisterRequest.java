package com.scaleurl.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name can be at most 100 characters")
        String name,

        @NotBlank(message = "Email is required")
        @Size(max = 254, message = "Email is too long")
        @Email(regexp = ValidationPatterns.EMAIL, message = "Enter a valid email address")
        String email,

        @NotBlank(message = "Password is required")
        @Pattern(regexp = ValidationPatterns.PASSWORD, message = ValidationPatterns.PASSWORD_MESSAGE)
        String password) {

    @Override
    public String toString() {
        return "RegisterRequest[name=" + name + ", email=<redacted>, password=<redacted>]";
    }
}
