package com.scaleurl.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.support.TestProperties;

class AliasServiceTest {

    private final UrlRepository repository = mock(UrlRepository.class);
    private final AliasService service = new AliasService(TestProperties.defaults(), repository);

    @Test
    void normalizesCaseAndWhitespace() {
        assertThat(service.normalizeAndValidate("  My-Portfolio_2026 ")).isEqualTo("my-portfolio_2026");
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "my-portfolio", "launch_2026", "a1b", "abcdefghijklmnopqrstuvwxyz0123456789abcdefghijklmn"})
    void acceptsValidAliases(String alias) {
        assertThat(service.normalizeAndValidate(alias)).isEqualTo(alias.toLowerCase());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "-leading", "trailing-", "_under", "has space", "emoji🙂", "slash/es", "dot.ted",
            "percent%20"})
    void rejectsInvalidAliases(String alias) {
        assertThatThrownBy(() -> service.normalizeAndValidate(alias))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ALIAS);
    }

    @Test
    void rejectsTooLongAlias() {
        assertThatThrownBy(() -> service.normalizeAndValidate("a".repeat(51)))
                .hasMessageContaining("between 3 and 50");
    }

    @ParameterizedTest
    @ValueSource(strings = {"api", "ADMIN", "Dashboard"})
    void rejectsReservedPathsCaseInsensitively(String alias) {
        assertThatThrownBy(() -> service.normalizeAndValidate(alias)).hasMessageContaining("reserved");
    }

    @Test
    void availabilityReportsTakenAliases() {
        when(repository.existsByShortCode("taken")).thenReturn(true);
        assertThat(service.checkAvailability("Taken").available()).isFalse();
        assertThat(service.checkAvailability("Taken").reason()).contains("taken");
        assertThat(service.checkAvailability("free-one").available()).isTrue();
    }

    @Test
    void availabilityReportsInvalidAliasesWithoutQueryingDatabase() {
        var result = service.checkAvailability("a b");
        assertThat(result.available()).isFalse();
        assertThat(result.reason()).contains("letters, numbers");
    }
}
