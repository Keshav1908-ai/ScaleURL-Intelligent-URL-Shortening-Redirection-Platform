package com.scaleurl.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.scaleurl.exception.InvalidUrlException;
import com.scaleurl.support.TestProperties;

class UrlValidatorTest {

    private final UrlValidator validator = new UrlValidator(TestProperties.defaults());

    @ParameterizedTest
    @CsvSource({
            "https://example.com, https://example.com",
            "https://example.com/products/electronics?id=12345, https://example.com/products/electronics?id=12345",
            "HTTPS://Example.COM/Path, https://example.com/Path",
            "http://sub.domain.example.co.uk:8080/a/b#frag, http://sub.domain.example.co.uk:8080/a/b#frag",
            "'  https://example.com/padded  ', https://example.com/padded",
            "https://example.com/a b, https://example.com/a%20b",
            "https://example.com/search?q[]=1, https://example.com/search?q%5B%5D=1",
            "https://example.com/%41ready-encoded, https://example.com/%41ready-encoded",
            "https://example.com/100%, https://example.com/100%25",
            "https://8.8.8.8/dns, https://8.8.8.8/dns",
    })
    void acceptsAndNormalizesValidUrls(String input, String expected) {
        assertThat(validator.validateAndNormalize(input)).isEqualTo(expected);
    }

    @Test
    void convertsInternationalDomainsToPunycode() {
        assertThat(validator.validateAndNormalize("https://bücher.example/straße"))
                .isEqualTo("https://xn--bcher-kva.example/stra%C3%9Fe");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "ftp://example.com/file",
            "file:///etc/passwd",
            "mailto:someone@example.com",
    })
    void rejectsUnsupportedSchemes(String url) {
        assertThatThrownBy(() -> validator.validateAndNormalize(url))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("http");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "example.com", "www.example.com/path", "https://", "https:///path",
            "https://exa mple.com", "https://-bad-.com", "https://example", "https://example.com:99999"})
    void rejectsMalformedUrls(String url) {
        assertThatThrownBy(() -> validator.validateAndNormalize(url)).isInstanceOf(InvalidUrlException.class);
    }

    @Test
    void rejectsCredentialsInUrl() {
        assertThatThrownBy(() -> validator.validateAndNormalize("https://paypal.com@evil.example/login"))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("credentials");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost:3000", "http://app.localhost", "http://127.0.0.1/admin", "http://10.0.0.5",
            "http://192.168.1.1", "http://172.16.0.1", "http://169.254.169.254/latest/meta-data",
            "http://0.0.0.0", "http://100.64.0.1", "http://[::1]/", "http://[fd00::1]/",
            "http://2130706433", "http://0x7f.0x0.0x0.0x1", "http://printer.local", "http://intranet"})
    void rejectsPrivateAndLocalDestinations(String url) {
        assertThatThrownBy(() -> validator.validateAndNormalize(url)).isInstanceOf(InvalidUrlException.class);
    }

    @Test
    void allowsPrivateHostsWhenConfigured() {
        UrlValidator permissive = new UrlValidator(TestProperties.withUrlRules(2048, true, List.of()));
        assertThat(permissive.validateAndNormalize("http://localhost:3000/x")).isEqualTo("http://localhost:3000/x");
    }

    @Test
    void rejectsLinksToScaleUrlItself() {
        UrlValidator selfAware = new UrlValidator(TestProperties.withBaseUrl("https://sclurl.io"));
        assertThatThrownBy(() -> selfAware.validateAndNormalize("https://sclurl.io/aB93xZ"))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("ScaleURL");
    }

    @Test
    void rejectsBlockedDomainsIncludingSubdomains() {
        UrlValidator blocking = new UrlValidator(TestProperties.withUrlRules(2048, false, List.of("malware.test")));
        assertThatThrownBy(() -> blocking.validateAndNormalize("https://cdn.malware.test/x"))
                .isInstanceOf(InvalidUrlException.class);
        assertThat(blocking.validateAndNormalize("https://notmalware.test/x")).isNotNull();
    }

    @Test
    void enforcesMaximumLength() {
        String longUrl = "https://example.com/" + "a".repeat(2100);
        assertThatThrownBy(() -> validator.validateAndNormalize(longUrl))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("2048");
    }

    @Test
    void rejectsControlCharacters() {
        assertThatThrownBy(() -> validator.validateAndNormalize("https://example.com/\r\nSet-Cookie:x"))
                .isInstanceOf(InvalidUrlException.class);
    }
}
