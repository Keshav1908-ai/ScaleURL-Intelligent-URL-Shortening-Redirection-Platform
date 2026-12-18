package com.scaleurl.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The sliding-window estimate and the Retry-After value derived from it. */
class RateLimitMathTest {

    private static final long WINDOW = 60_000;

    @Test
    void whenCurrentWindowIsFullWaitAtLeastUntilNextWindow() {
        // 10/10 used, 15s into the window: nothing frees up before the window ends (45s).
        long retry = RateLimitService.retryAfterSeconds(10, WINDOW, 15_000, 10, 0);
        assertThat(retry).isGreaterThanOrEqualTo(45);
        assertThat(retry).isLessThanOrEqualTo(60 + 45);
    }

    @Test
    void previousWindowWeightDecaysOverTime() {
        // limit 10, previous window had 10, current has 2, 30s in: estimate = 10*0.5 + 2 = 7 → allowed path.
        // With current=5: estimate = 5 + 5 = 10 → blocked; needs previous weight ≤ 0.4 → e' ≥ 36s → wait 6s.
        long retry = RateLimitService.retryAfterSeconds(10, WINDOW, 30_000, 5, 10);
        assertThat(retry).isEqualTo(6);
    }

    @Test
    void retryAfterIsAlwaysAtLeastOneSecond() {
        assertThat(RateLimitService.retryAfterSeconds(10, WINDOW, 59_999, 5, 1)).isGreaterThanOrEqualTo(1);
    }
}
