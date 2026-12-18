package com.scaleurl.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Changing the email requires the current password. */
public record UpdateProfileRequest(
        @NotBlank(message = "Name is required") @Size(max = 100, message = "Name can be at most 100 characters")
        String name,
        @NotBlank(message = "Email is required") @Size(max = 254)
        @Email(regexp = ValidationPatterns.EMAIL, message = "Enter a valid email address")
        String email,
        @Size(max = 200) String currentPassword) {

    @Override
    public String toString() {
        return "UpdateProfileRequest[name=" + name + ", <redacted>]";
    }
}
