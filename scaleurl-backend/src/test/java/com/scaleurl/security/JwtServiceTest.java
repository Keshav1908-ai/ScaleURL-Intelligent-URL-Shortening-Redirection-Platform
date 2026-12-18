package com.scaleurl.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.Role;
import com.scaleurl.entity.User;
import com.scaleurl.support.TestProperties;

class JwtServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final AppProperties props = TestProperties.defaults();

    private static User user() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(UUID.randomUUID());
        when(user.getEmail()).thenReturn("dev@example.com");
        when(user.getRole()).thenReturn(Role.ADMIN);
        return user;
    }

    @Test
    void issuedTokenRoundTripsClaims() {
        JwtService jwt = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC));
        User user = user();
        UUID session = UUID.randomUUID();

        AuthUser parsed = jwt.parse(jwt.issueAccessToken(user, session));

        assertThat(parsed.id()).isEqualTo(user.getId());
        assertThat(parsed.email()).isEqualTo("dev@example.com");
        assertThat(parsed.role()).isEqualTo(Role.ADMIN);
        assertThat(parsed.sessionId()).isEqualTo(session);
    }

    @Test
    void expiredTokensAreReportedAsExpired() {
        String token = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC)).issueAccessToken(user(), UUID.randomUUID());
        JwtService later = new JwtService(props, Clock.fixed(NOW.plus(Duration.ofMinutes(20)), ZoneOffset.UTC));

        assertThatThrownBy(() -> later.parse(token))
                .isInstanceOf(JwtService.TokenValidationException.class)
                .satisfies(e -> assertThat(((JwtService.TokenValidationException) e).isExpired()).isTrue());
    }

    @Test
    void tamperedTokensAreRejected() {
        JwtService jwt = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC));
        String token = jwt.issueAccessToken(user(), UUID.randomUUID());
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "x." + parts[2];

        assertThatThrownBy(() -> jwt.parse(tampered)).isInstanceOf(JwtService.TokenValidationException.class);
        assertThatThrownBy(() -> jwt.parse("not-a-jwt")).isInstanceOf(JwtService.TokenValidationException.class);
    }

    @Test
    void tokensSignedWithAnotherKeyAreRejected() {
        AppProperties.Jwt other = new AppProperties.Jwt("a-completely-different-secret-0123456789", false,
                "scaleurl", Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofDays(1), "rt", false,
                Duration.ofSeconds(10));
        AppProperties otherProps = new AppProperties(props.publicBaseUrl(), props.frontendUrl(), props.cors(), other,
                props.shortCode(), props.alias(), props.url(), props.links(), props.guest(), props.cache(),
                props.analytics(), props.rateLimit(), props.cleanup(), props.admin(), props.mail());
        String foreign = new JwtService(otherProps, Clock.systemUTC()).issueAccessToken(user(), UUID.randomUUID());

        assertThatThrownBy(() -> new JwtService(props, Clock.systemUTC()).parse(foreign))
                .isInstanceOf(JwtService.TokenValidationException.class);
    }

    @Test
    void refusesToStartWithShortSecretOrMissingSecretOutsideDev() {
        AppProperties.Jwt weak = new AppProperties.Jwt("short", false, "scaleurl", Duration.ofMinutes(15),
                Duration.ofDays(30), Duration.ofDays(1), "rt", false, Duration.ofSeconds(10));
        AppProperties.Jwt missing = new AppProperties.Jwt("", false, "scaleurl", Duration.ofMinutes(15),
                Duration.ofDays(30), Duration.ofDays(1), "rt", false, Duration.ofSeconds(10));
        for (AppProperties.Jwt jwt : new AppProperties.Jwt[]{weak, missing}) {
            AppProperties p = new AppProperties(props.publicBaseUrl(), props.frontendUrl(), props.cors(), jwt,
                    props.shortCode(), props.alias(), props.url(), props.links(), props.guest(), props.cache(),
                    props.analytics(), props.rateLimit(), props.cleanup(), props.admin(), props.mail());
            assertThatThrownBy(() -> new JwtService(p, Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
        }
    }
}
