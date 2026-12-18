package com.scaleurl.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.request.CreateUrlRequest;
import com.scaleurl.entity.Role;
import com.scaleurl.entity.Url;
import com.scaleurl.exception.AliasUnavailableException;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.InvalidUrlException;
import com.scaleurl.repository.UrlJdbcRepository;
import com.scaleurl.repository.UrlJdbcRepository.NewUrl;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.repository.UserPreferencesRepository;
import com.scaleurl.security.AuthUser;
import com.scaleurl.support.TestProperties;
import com.scaleurl.util.UrlValidator;

class UrlServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final AppProperties props = TestProperties.defaults();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UrlRepository urlRepository = mock(UrlRepository.class);
    private final UrlJdbcRepository jdbcRepository = mock(UrlJdbcRepository.class);
    private final UserPreferencesRepository preferences = mock(UserPreferencesRepository.class);
    private final ShortCodeGenerator generator = mock(ShortCodeGenerator.class);
    private final CacheService cache = mock(CacheService.class);
    private final UrlService service = new UrlService(urlRepository, jdbcRepository, preferences,
            new UrlValidator(props), new AliasService(props, urlRepository), generator,
            new ExpirationPolicy(props, clock), cache, new LinkMapper(props, clock), props, clock);
    private final AuthUser user = new AuthUser(UUID.randomUUID(), "u@example.com", Role.USER, UUID.randomUUID());

    private void stubLoadAfterInsert() {
        Url url = mock(Url.class);
        when(url.getShortCode()).thenReturn("code");
        when(url.status(any())).thenReturn(com.scaleurl.entity.LinkStatus.ACTIVE);
        when(urlRepository.findById(any())).thenReturn(Optional.of(url));
        when(preferences.findById(any())).thenReturn(Optional.empty());
    }

    @Test
    void takenAliasYieldsConflictInsteadOfDuplicate() {
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(false);

        assertThatThrownBy(() -> service.create(
                new CreateUrlRequest("https://example.com", "My-Alias", null, null), user))
                .isInstanceOf(AliasUnavailableException.class)
                .hasMessageContaining("my-alias");
    }

    @Test
    void aliasIsStoredNormalizedAsCanonicalShortCode() {
        stubLoadAfterInsert();
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(true);

        service.create(new CreateUrlRequest("https://example.com", "  Launch-2026 ", "  Title ", null), user);

        ArgumentCaptor<NewUrl> captor = ArgumentCaptor.forClass(NewUrl.class);
        verify(jdbcRepository).insertIfAbsent(captor.capture());
        assertThat(captor.getValue().shortCode()).isEqualTo("launch-2026");
        assertThat(captor.getValue().customAlias()).isEqualTo("launch-2026");
        assertThat(captor.getValue().title()).isEqualTo("Title");
        assertThat(captor.getValue().userId()).isEqualTo(user.id());
        verify(cache).putAfterCommit(any());
    }

    @Test
    void generatedCodeCollisionsAreRetried() {
        stubLoadAfterInsert();
        when(generator.generate(anyInt())).thenReturn("aaaaaaa", "bbbbbbb", "ccccccc");
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(false, false, true);

        service.create(new CreateUrlRequest("https://example.com", null, null, null), user);

        ArgumentCaptor<NewUrl> captor = ArgumentCaptor.forClass(NewUrl.class);
        verify(jdbcRepository, times(3)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(NewUrl::shortCode)
                .containsExactly("aaaaaaa", "bbbbbbb", "ccccccc");
        assertThat(captor.getValue().customAlias()).isNull();
    }

    @Test
    void reservedGeneratedCodesAreSkipped() {
        stubLoadAfterInsert();
        when(generator.generate(anyInt())).thenReturn("Admin", "x7Kp2Qa");
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(true);

        service.create(new CreateUrlRequest("https://example.com", null, null, null), user);

        ArgumentCaptor<NewUrl> captor = ArgumentCaptor.forClass(NewUrl.class);
        verify(jdbcRepository, times(1)).insertIfAbsent(captor.capture());
        assertThat(captor.getValue().shortCode()).isEqualTo("x7Kp2Qa");
    }

    @Test
    void exhaustedRetriesFailCleanly() {
        when(preferences.findById(any())).thenReturn(Optional.empty());
        when(generator.generate(anyInt())).thenReturn("collide");
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(false);

        assertThatThrownBy(() -> service.create(new CreateUrlRequest("https://example.com", null, null, null), user))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.SHORT_CODE_SPACE_EXHAUSTED);
        verify(jdbcRepository, times(props.shortCode().maxAttempts())).insertIfAbsent(any());
    }

    @Test
    void invalidDestinationIsRejectedBeforeAnyInsert() {
        assertThatThrownBy(() -> service.create(new CreateUrlRequest("javascript:alert(1)", null, null, null), user))
                .isInstanceOf(InvalidUrlException.class);
        verify(jdbcRepository, never()).insertIfAbsent(any());
    }

    @Test
    void guestLinksGetDefaultExpiryAndNoTitle() {
        stubLoadAfterInsert();
        when(generator.generate(anyInt())).thenReturn("guest01");
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(true);

        service.create(new CreateUrlRequest("https://example.com", null, "ignored", null), null);

        ArgumentCaptor<NewUrl> captor = ArgumentCaptor.forClass(NewUrl.class);
        verify(jdbcRepository).insertIfAbsent(captor.capture());
        assertThat(captor.getValue().userId()).isNull();
        assertThat(captor.getValue().title()).isNull();
        assertThat(captor.getValue().expiresAt()).isEqualTo(NOW.plus(props.guest().defaultExpiry()));
    }

    @Test
    void userPreferredCodeLengthIsUsed() {
        stubLoadAfterInsert();
        var prefs = new com.scaleurl.entity.UserPreferences(user.id(), (short) 10);
        when(preferences.findById(user.id())).thenReturn(Optional.of(prefs));
        when(generator.generate(10)).thenReturn("abcdefghij");
        when(jdbcRepository.insertIfAbsent(any())).thenReturn(true);

        service.create(new CreateUrlRequest("https://example.com", null, null, null), user);

        verify(generator).generate(10);
    }
}
