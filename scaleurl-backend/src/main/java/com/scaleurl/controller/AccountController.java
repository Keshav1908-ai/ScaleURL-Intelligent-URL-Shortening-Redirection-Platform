package com.scaleurl.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.dto.request.ChangePasswordRequest;
import com.scaleurl.dto.request.UpdatePreferencesRequest;
import com.scaleurl.dto.request.UpdateProfileRequest;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.dto.response.NotificationResponse;
import com.scaleurl.dto.response.PreferencesResponse;
import com.scaleurl.dto.response.SessionResponse;
import com.scaleurl.dto.response.UserResponse;
import com.scaleurl.security.AuthUser;
import com.scaleurl.security.RateLimited;
import com.scaleurl.service.AccountService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/account")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PutMapping("/profile")
    public ApiResponse<UserResponse> updateProfile(@AuthenticationPrincipal AuthUser user,
                                                   @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(accountService.updateProfile(user, request), "Profile updated");
    }

    @PutMapping("/preferences")
    public ApiResponse<PreferencesResponse> updatePreferences(@AuthenticationPrincipal AuthUser user,
                                                              @Valid @RequestBody UpdatePreferencesRequest request) {
        return ApiResponse.ok(accountService.updatePreferences(user, request), "Preferences saved");
    }

    @PostMapping("/password")
    @RateLimited("auth")
    public ApiResponse<Void> changePassword(@AuthenticationPrincipal AuthUser user,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        accountService.changePassword(user, request);
        return ApiResponse.message("Password changed. Other sessions have been signed out.");
    }

    @GetMapping("/sessions")
    public ApiResponse<List<SessionResponse>> sessions(@AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(accountService.sessions(user));
    }

    @DeleteMapping("/sessions/{id}")
    public ApiResponse<Void> revokeSession(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        accountService.revokeSession(user, id);
        return ApiResponse.message("Session signed out");
    }

    @GetMapping("/notifications")
    public ApiResponse<List<NotificationResponse>> notifications(@AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(accountService.notifications(user));
    }
}
