package com.scaleurl.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.scaleurl.entity.LinkStatus;
import com.scaleurl.exception.ApiException;
import com.scaleurl.support.TestProperties;

class ExpirationPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final ExpirationPolicy policy = new ExpirationPolicy(TestProperties.defaults(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void usersGetNoExpiryByDefault() {
        assertThat(policy.forCreate(null, false)).isNull();
    }

    @Test
    void guestsGetSevenDayDefault() {
        assertThat(policy.forCreate(null, true)).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    @Test
    void acceptsFutureExpiry() {
        Instant tomorrow = NOW.plus(Duration.ofDays(1));
        assertThat(policy.forCreate(tomorrow, false)).isEqualTo(tomorrow);
    }

    @Test
    void rejectsPastOrImminentExpiry() {
        assertThatThrownBy(() -> policy.forCreate(NOW.minusSeconds(1), false))
                .isInstanceOf(ApiException.class).hasMessageContaining("future");
        assertThatThrownBy(() -> policy.forCreate(NOW.plusSeconds(30), false))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void enforcesMaximumExpiryForUsersAndGuests() {
        assertThatThrownBy(() -> policy.forCreate(NOW.plus(Duration.ofDays(3651)), false))
                .hasMessageContaining("3650");
        assertThatThrownBy(() -> policy.forCreate(NOW.plus(Duration.ofDays(31)), true))
                .hasMessageContaining("Guest");
        assertThat(policy.forCreate(NOW.plus(Duration.ofDays(30)), true)).isNotNull();
    }

    @Test
    void updateKeepsUnchangedPastExpirySoOtherFieldsCanBeEdited() {
        Instant past = NOW.minus(Duration.ofDays(2));
        assertThat(policy.forUpdate(past, past)).isEqualTo(past);
        assertThatThrownBy(() -> policy.forUpdate(NOW.minus(Duration.ofDays(1)), past))
                .isInstanceOf(ApiException.class);
        assertThat(policy.forUpdate(null, past)).isNull();
    }

    @Test
    void linkStatusPrecedence() {
        assertThat(LinkStatus.of(true, null, NOW)).isEqualTo(LinkStatus.ACTIVE);
        assertThat(LinkStatus.of(true, NOW.plusSeconds(1), NOW)).isEqualTo(LinkStatus.ACTIVE);
        assertThat(LinkStatus.of(true, NOW, NOW)).isEqualTo(LinkStatus.EXPIRED);
        assertThat(LinkStatus.of(false, NOW.minusSeconds(1), NOW)).isEqualTo(LinkStatus.DISABLED);
    }
}
