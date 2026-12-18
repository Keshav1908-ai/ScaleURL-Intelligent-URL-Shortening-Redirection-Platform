package com.scaleurl.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.dto.request.ForgotPasswordRequest;
import com.scaleurl.dto.request.LoginRequest;
import com.scaleurl.dto.request.RegisterRequest;
import com.scaleurl.dto.request.ResetPasswordRequest;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.dto.response.AuthResponse;
import com.scaleurl.dto.response.UserResponse;
import com.scaleurl.security.AuthUser;
import com.scaleurl.security.RateLimited;
import com.scaleurl.security.RefreshTokenCookies;
import com.scaleurl.service.AccountService;
import com.scaleurl.service.AuthService;
import com.scaleurl.service.AuthService.AuthResult;
import com.scaleurl.service.PasswordResetService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AccountService accountService;
    private final PasswordResetService passwordResetService;
    private final RefreshTokenCookies cookies;

    public AuthController(AuthService authService, AccountService accountService,
                          PasswordResetService passwordResetService, RefreshTokenCookies cookies) {
        this.authService = authService;
        this.accountService = accountService;
        this.passwordResetService = passwordResetService;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @RateLimited("auth")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request,
                                                              HttpServletRequest http) {
        AuthResult result = authService.register(request, http.getHeader(HttpHeaders.USER_AGENT));
        return withCookie(HttpStatus.CREATED, result, "Account created");
    }

    @PostMapping("/login")
    @RateLimited("auth")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request,
                                                           HttpServletRequest http) {
        AuthResult result = authService.login(request, http.getHeader(HttpHeaders.USER_AGENT));
        return withCookie(HttpStatus.OK, result, null);
    }

    /** Exchanges the HttpOnly refresh cookie for a new access token (and rotates the cookie). */
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(HttpServletRequest http) {
        AuthResult result = authService.refresh(cookies.read(http).orElse(null));
        return withCookie(HttpStatus.OK, result, null);
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest http) {
        authService.logout(cookies.read(http).orElse(null));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .body(ApiResponse.message("Signed out"));
    }

    @GetMapping("/me")
    public ApiResponse<UserResponse> me(@AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(accountService.me(user));
    }

    @PostMapping("/forgot-password")
    @RateLimited("auth")
    public ApiResponse<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        passwordResetService.requestReset(request.email());
        return ApiResponse.message("If an account exists for that email, a reset link has been sent.");
    }

    @PostMapping("/reset-password")
    @RateLimited("auth")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.token(), request.password());
        return ApiResponse.message("Password updated. You can now sign in with your new password.");
    }

    private ResponseEntity<ApiResponse<AuthResponse>> withCookie(HttpStatus status, AuthResult result, String message) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookies.create(result.refreshToken(), result.persistentCookie()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.ok(result.response(), message));
    }
}
