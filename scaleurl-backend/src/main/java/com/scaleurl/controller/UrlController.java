package com.scaleurl.controller;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.dto.request.BulkDeleteRequest;
import com.scaleurl.dto.request.CreateUrlRequest;
import com.scaleurl.dto.request.UpdateStatusRequest;
import com.scaleurl.dto.request.UpdateUrlRequest;
import com.scaleurl.dto.response.AliasAvailabilityResponse;
import com.scaleurl.dto.response.ApiResponse;
import com.scaleurl.dto.response.BulkDeleteResponse;
import com.scaleurl.dto.response.PageResponse;
import com.scaleurl.dto.response.UrlResponse;
import com.scaleurl.security.AuthUser;
import com.scaleurl.security.RateLimited;
import com.scaleurl.service.AliasService;
import com.scaleurl.service.UrlService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/urls")
public class UrlController {

    private final UrlService urlService;
    private final AliasService aliasService;

    public UrlController(UrlService urlService, AliasService aliasService) {
        this.urlService = urlService;
        this.aliasService = aliasService;
    }

    /** Works for signed-in users and (with restrictions) for guests. */
    @PostMapping
    @RateLimited(value = "create-user", anonymous = "create-guest")
    public ResponseEntity<ApiResponse<UrlResponse>> create(@Valid @RequestBody CreateUrlRequest request,
                                                           @AuthenticationPrincipal AuthUser user) {
        UrlResponse created = urlService.create(request, user);
        return ResponseEntity.created(URI.create("/api/v1/urls/" + created.id()))
                .body(ApiResponse.ok(created, "Short link created"));
    }

    @GetMapping
    public ApiResponse<PageResponse<UrlResponse>> list(@AuthenticationPrincipal AuthUser user,
                                                       @RequestParam(required = false) String q,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(defaultValue = "createdAt") String sort,
                                                       @RequestParam(defaultValue = "desc") String direction,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(urlService.list(user.id(), q, LinkStatusParam.parse(status), sort, direction, page, size));
    }

    /** Advisory availability check for instant UI feedback; creation re-checks atomically. */
    @GetMapping("/check-alias")
    @RateLimited("check-alias")
    public ApiResponse<AliasAvailabilityResponse> checkAlias(@RequestParam String alias) {
        return ApiResponse.ok(aliasService.checkAvailability(alias));
    }

    @GetMapping("/{id}")
    public ApiResponse<UrlResponse> get(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(urlService.get(id, user));
    }

    @PutMapping("/{id}")
    public ApiResponse<UrlResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateUrlRequest request,
                                           @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(urlService.update(id, request, user), "Link updated");
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<UrlResponse> setStatus(@PathVariable UUID id, @Valid @RequestBody UpdateStatusRequest request,
                                              @AuthenticationPrincipal AuthUser user) {
        UrlResponse updated = urlService.setActive(id, request.active(), user);
        return ApiResponse.ok(updated, request.active() ? "Link enabled" : "Link disabled");
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        urlService.delete(id, user);
        return ApiResponse.message("Link deleted");
    }

    @PostMapping("/bulk-delete")
    public ApiResponse<BulkDeleteResponse> bulkDelete(@Valid @RequestBody BulkDeleteRequest request,
                                                      @AuthenticationPrincipal AuthUser user) {
        BulkDeleteResponse result = urlService.bulkDelete(request.ids(), user);
        return ApiResponse.ok(result, result.deleted() + " link(s) deleted");
    }
}
