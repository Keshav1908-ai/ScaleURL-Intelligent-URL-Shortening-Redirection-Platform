package com.scaleurl.controller;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.dto.request.AdminUpdateUserRequest;
import com.scaleurl.dto.request.UpdateStatusRequest;
import com.scaleurl.dto.response.AdminResponses.AdminUrl;
import com.scaleurl.dto.response.AdminResponses.AdminUser;
import com.scaleurl.dto.response.AdminResponses.AuditEntry;
import com.scaleurl.dto.response.AdminResponses.Overview;
import com.scaleurl.dto.response.AdminResponses.SystemHealth;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.dto.response.PageResponse;
import com.scaleurl.security.AuthUser;
import com.scaleurl.service.AdminService;

import jakarta.validation.Valid;

/** Restricted to ROLE_ADMIN by SecurityConfig ("/api/v1/admin/**"). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/overview")
    public ApiResponse<Overview> overview() {
        return ApiResponse.ok(adminService.overview());
    }

    @GetMapping("/users")
    public ApiResponse<PageResponse<AdminUser>> users(@RequestParam(required = false) String q,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.users(q, page, size));
    }

    @PatchMapping("/users/{id}")
    public ApiResponse<AdminUser> updateUser(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID id,
                                             @Valid @RequestBody AdminUpdateUserRequest request) {
        return ApiResponse.ok(adminService.updateUser(admin, id, request), "User updated");
    }

    @GetMapping("/urls")
    public ApiResponse<PageResponse<AdminUrl>> urls(@RequestParam(required = false) String q,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(defaultValue = "createdAt") String sort,
                                                    @RequestParam(defaultValue = "desc") String direction,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.urls(q, LinkStatusParam.parse(status), sort, direction, page, size));
    }

    @PatchMapping("/urls/{id}/status")
    public ApiResponse<AdminUrl> setUrlStatus(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID id,
                                              @Valid @RequestBody UpdateStatusRequest request) {
        return ApiResponse.ok(adminService.setUrlActive(admin, id, request.active()));
    }

    @DeleteMapping("/urls/{id}")
    public ApiResponse<Void> deleteUrl(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID id) {
        adminService.deleteUrl(admin, id);
        return ApiResponse.message("Link deleted");
    }

    @GetMapping("/system-health")
    public ApiResponse<SystemHealth> systemHealth() {
        return ApiResponse.ok(adminService.systemHealth());
    }

    @GetMapping("/audit-log")
    public ApiResponse<PageResponse<AuditEntry>> auditLog(@RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.auditLog(page, size));
    }
}
