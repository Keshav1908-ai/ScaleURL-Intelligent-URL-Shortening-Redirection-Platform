package com.scaleurl.service;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.LinkGoneException;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.service.CacheService.CachedLink;

/**
 * Resolves a short code to its destination: Redis first, PostgreSQL on a miss.
 * Hot links are served without touching the database; unknown codes are
 * negatively cached so scanners cannot hammer PostgreSQL.
 */
@Service
public class RedirectService {

    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]{3,64}$");

    public record Resolution(UUID linkId, String destination) {
    }

    private final CacheService cache;
    private final UrlRepository urlRepository;
    private final Clock clock;

    public RedirectService(CacheService cache, UrlRepository urlRepository, Clock clock) {
        this.cache = cache;
        this.urlRepository = urlRepository;
        this.clock = clock;
    }

    /**
     * @throws ResourceNotFoundException for unknown or deleted codes (404)
     * @throws LinkGoneException         for disabled or expired links (410)
     */
    public Resolution resolve(String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            throw notFound();
        }
        CachedLink link = lookup(code);
        if (!link.exists()) {
            // Aliases are stored lower-case; accept /My-Alias for /my-alias.
            String lower = code.toLowerCase(Locale.ROOT);
            if (!lower.equals(code)) {
                link = lookup(lower);
                code = lower;
            }
            if (!link.exists()) {
                throw notFound();
            }
        }
        if (!link.active()) {
            throw LinkGoneException.disabled();
        }
        if (link.expiresAt() != null && !link.expiresAt().isAfter(clock.instant())) {
            cache.evict(code);
            throw LinkGoneException.expired();
        }
        return new Resolution(link.id(), link.originalUrl());
    }

    private CachedLink lookup(String code) {
        Optional<CachedLink> cached = cache.get(code);
        if (cached.isPresent()) {
            return cached.get();
        }
        return urlRepository.findByShortCode(code)
                .map(url -> {
                    CachedLink link = CachedLink.of(url);
                    cache.cacheIfNewer(link, code);
                    return link;
                })
                .orElseGet(() -> {
                    cache.cacheMissing(code);
                    return new CachedLink(CacheService.State.MISSING, null, null, false, null, -1);
                });
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException(ErrorCode.LINK_NOT_FOUND, "This short link does not exist");
    }
}
