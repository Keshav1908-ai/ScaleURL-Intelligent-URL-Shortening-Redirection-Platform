package com.scaleurl.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.scaleurl.entity.Url;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.LinkGoneException;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.service.CacheService.CachedLink;
import com.scaleurl.service.CacheService.State;

class RedirectServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private static final UUID ID = UUID.randomUUID();

    private final CacheService cache = mock(CacheService.class);
    private final UrlRepository repository = mock(UrlRepository.class);
    private final RedirectService service = new RedirectService(cache, repository, Clock.fixed(NOW, ZoneOffset.UTC));

    private static CachedLink present(boolean active, Instant expiresAt) {
        return new CachedLink(State.PRESENT, ID, "https://example.com/target", active, expiresAt, 3);
    }

    private static Url url(boolean active, Instant expiresAt) {
        Url url = mock(Url.class);
        when(url.getId()).thenReturn(ID);
        when(url.getOriginalUrl()).thenReturn("https://example.com/target");
        when(url.isActive()).thenReturn(active);
        when(url.getExpiresAt()).thenReturn(expiresAt);
        when(url.getVersion()).thenReturn(3L);
        return url;
    }

    @Test
    void cacheHitResolvesWithoutTouchingDatabase() {
        when(cache.get("aB93xZ")).thenReturn(Optional.of(present(true, null)));

        var resolution = service.resolve("aB93xZ");

        assertThat(resolution.destination()).isEqualTo("https://example.com/target");
        assertThat(resolution.linkId()).isEqualTo(ID);
        verifyNoInteractions(repository);
    }

    @Test
    void cacheMissFallsBackToDatabaseAndPopulatesCache() {
        when(cache.get("aB93xZ")).thenReturn(Optional.empty());
        Url url = url(true, null);
        when(repository.findByShortCode("aB93xZ")).thenReturn(Optional.of(url));

        var resolution = service.resolve("aB93xZ");

        assertThat(resolution.destination()).isEqualTo("https://example.com/target");
        verify(cache).cacheIfNewer(any(CachedLink.class), eq("aB93xZ"));
    }

    @Test
    void unknownCodeIsNotFoundAndNegativelyCached() {
        when(cache.get(anyString())).thenReturn(Optional.empty());
        when(repository.findByShortCode(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolve("nope123"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(cache).cacheMissing("nope123");
    }

    @Test
    void negativeCacheEntryShortCircuitsDatabase() {
        when(cache.get("gone99")).thenReturn(Optional.of(new CachedLink(State.MISSING, null, null, false, null, -1)));

        assertThatThrownBy(() -> service.resolve("gone99")).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void deletedTombstoneIsNotFound() {
        when(cache.get("deleted1")).thenReturn(Optional.of(new CachedLink(State.DELETED, null, null, false, null, 9)));

        assertThatThrownBy(() -> service.resolve("deleted1")).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void disabledLinkIsGone() {
        when(cache.get("off1234")).thenReturn(Optional.of(present(false, null)));

        assertThatThrownBy(() -> service.resolve("off1234"))
                .isInstanceOf(LinkGoneException.class)
                .extracting(e -> ((LinkGoneException) e).getErrorCode())
                .isEqualTo(ErrorCode.LINK_DISABLED);
    }

    @Test
    void expiredLinkIsGoneAndEvictedFromCache() {
        when(cache.get("old1234")).thenReturn(Optional.of(present(true, NOW.minus(Duration.ofMinutes(1)))));

        assertThatThrownBy(() -> service.resolve("old1234"))
                .isInstanceOf(LinkGoneException.class)
                .extracting(e -> ((LinkGoneException) e).getErrorCode())
                .isEqualTo(ErrorCode.LINK_EXPIRED);
        verify(cache).evict("old1234");
    }

    @Test
    void linkExpiringExactlyNowIsExpired() {
        when(cache.get("edge123")).thenReturn(Optional.of(present(true, NOW)));
        assertThatThrownBy(() -> service.resolve("edge123")).isInstanceOf(LinkGoneException.class);
    }

    @Test
    void mixedCaseAliasFallsBackToLowerCase() {
        when(cache.get(anyString())).thenReturn(Optional.empty());
        when(repository.findByShortCode("My-Portfolio")).thenReturn(Optional.empty());
        Url url = url(true, null);
        when(repository.findByShortCode("my-portfolio")).thenReturn(Optional.of(url));

        assertThat(service.resolve("My-Portfolio").destination()).isEqualTo("https://example.com/target");
    }

    @Test
    void malformedCodesAreRejectedWithoutLookups() {
        assertThatThrownBy(() -> service.resolve("a/b")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.resolve("x")).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(repository);
        verify(cache, never()).get(anyString());
    }
}
