package com.scaleurl.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.scaleurl.util.UserAgentParser.ParsedUserAgent;

class UserAgentAndReferrerParserTest {

    @ParameterizedTest(name = "{1} / {2} / {3}")
    @CsvSource(delimiter = '|', value = {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36|Desktop|Chrome|Windows",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0|Desktop|Edge|Windows",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15|Desktop|Safari|macOS",
            "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0|Desktop|Firefox|Linux",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1|Mobile|Safari|iOS",
            "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/131.0 Mobile/15E148 Safari/604.1|Tablet|Chrome|iOS",
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36|Mobile|Chrome|Android",
            "Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36|Tablet|Chrome|Android",
            "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/25.0 Chrome/121.0 Mobile Safari/537.36|Mobile|Samsung Internet|Android",
            "Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36|Desktop|Chrome|ChromeOS",
            "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)|Bot|Bot|Unknown",
            "curl/8.5.0|Bot|Bot|Unknown",
            "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)|Bot|Bot|Unknown",
    })
    void classifiesCommonUserAgents(String userAgent, String device, String browser, String os) {
        ParsedUserAgent parsed = UserAgentParser.parse(userAgent);
        assertThat(parsed.deviceType()).isEqualTo(device);
        assertThat(parsed.browser()).isEqualTo(browser);
        assertThat(parsed.operatingSystem()).isEqualTo(os);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void missingUserAgentIsUnknown(String userAgent) {
        assertThat(UserAgentParser.parse(userAgent))
                .isEqualTo(new ParsedUserAgent("Unknown", "Unknown", "Unknown"));
    }

    @ParameterizedTest
    @CsvSource({
            "https://www.google.com/search?q=private+terms, google.com",
            "https://news.ycombinator.com/item?id=1, news.ycombinator.com",
            "https://T.CO/abc, t.co",
    })
    void reducesReferrerToHost(String referer, String expected) {
        assertThat(ReferrerParser.toHost(referer, "sclurl.io")).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not a url", "https://www.sclurl.io/x", "https://sclurl.io/dashboard"})
    void treatsMissingInvalidOrSelfReferrersAsDirect(String referer) {
        assertThat(ReferrerParser.toHost(referer, "sclurl.io")).isNull();
    }
}
