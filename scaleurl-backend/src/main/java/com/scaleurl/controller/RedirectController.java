package com.scaleurl.controller;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.scaleurl.config.AppProperties;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.LinkGoneException;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.security.RateLimited;
import com.scaleurl.service.ClickTrackingService;
import com.scaleurl.service.RedirectService;
import com.scaleurl.service.RedirectService.Resolution;
import com.scaleurl.util.ErrorPageRenderer;

import jakarta.servlet.http.HttpServletRequest;

/**
 * GET /{code}: the hot path. Resolves via Redis (falling back to PostgreSQL),
 * hands the click to the async pipeline and returns 302. Browsers get a
 * friendly HTML page for unknown (404), expired or disabled (410) links;
 * API clients get the JSON error envelope.
 */
@RestController
public class RedirectController {

    private final RedirectService redirectService;
    private final ClickTrackingService clickTrackingService;
    private final AppProperties properties;

    public RedirectController(RedirectService redirectService, ClickTrackingService clickTrackingService,
                              AppProperties properties) {
        this.redirectService = redirectService;
        this.clickTrackingService = clickTrackingService;
        this.properties = properties;
    }

    @GetMapping("/")
    public ResponseEntity<Void> root() {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(properties.frontendUrl())).build();
    }

    @GetMapping("/{code:[A-Za-z0-9_-]{3,64}}")
    @RateLimited("redirect")
    public ResponseEntity<?> redirect(@PathVariable String code, HttpServletRequest request) {
        try {
            Resolution resolution = redirectService.resolve(code);
            if (!"HEAD".equalsIgnoreCase(request.getMethod())) {
                clickTrackingService.track(resolution.linkId(), request.getRemoteAddr(),
                        request.getHeader(HttpHeaders.USER_AGENT), request.getHeader(HttpHeaders.REFERER),
                        request.getHeader(properties.analytics().countryHeader()));
            }
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(resolution.destination()))
                    // Every visit must reach us to be counted; never let browsers cache the redirect.
                    .header(HttpHeaders.CACHE_CONTROL, "private, no-store, max-age=0")
                    .build();
        } catch (ResourceNotFoundException | LinkGoneException e) {
            if (!prefersHtml(request)) {
                throw e;
            }
            return htmlError(e);
        }
    }

    private ResponseEntity<String> htmlError(ApiException e) {
        ErrorCode code = e.getErrorCode();
        String title;
        String body;
        if (code == ErrorCode.LINK_EXPIRED) {
            title = "This link has expired";
            body = "The owner set this short link to stop working after a certain date, and that date has passed.";
        } else if (code == ErrorCode.LINK_DISABLED) {
            title = "This link is turned off";
            body = "The owner of this short link has disabled it. It may be turned back on later.";
        } else {
            title = "Link not found";
            body = "We couldn't find a short link at this address. Check for typos, or the link may have been deleted.";
        }
        return ResponseEntity.status(code.status())
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ErrorPageRenderer.render(code.status().value(), title, body, properties.frontendUrl()));
    }

    /** Browsers send text/html in Accept; API clients and tests asking for JSON get the JSON envelope. */
    private static boolean prefersHtml(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains("text/html");
    }
}
