package com.scaleurl.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Base62EncoderTest {

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 61, 62, 3843, 3844, 1_000_000L, 56_800_235_583L, Long.MAX_VALUE})
    void encodeDecodeRoundTrip(long value) {
        assertThat(Base62Encoder.decode(Base62Encoder.encode(value))).isEqualTo(value);
    }

    @Test
    void encodesKnownValues() {
        assertThat(Base62Encoder.encode(0)).isEqualTo("0");
        assertThat(Base62Encoder.encode(61)).isEqualTo("z");
        assertThat(Base62Encoder.encode(62)).isEqualTo("10");
    }

    @Test
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> Base62Encoder.encode(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.decode("ab-c")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.decode("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.random(0, new Random())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void randomCodesHaveRequestedLengthAndAlphabet() {
        SecureRandom random = new SecureRandom();
        for (int length = 5; length <= 12; length++) {
            String code = Base62Encoder.random(length, random);
            assertThat(code).hasSize(length);
            assertThat(Base62Encoder.isBase62(code)).isTrue();
        }
    }

    @Test
    void randomCodesDoNotRepeatInLargeSample() {
        SecureRandom random = new SecureRandom();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100_000; i++) {
            seen.add(Base62Encoder.random(7, random));
        }
        // 62^7 ≈ 3.5e12 possibilities: a collision in 1e5 draws has probability ≈ 0.0014.
        assertThat(seen.size()).isGreaterThanOrEqualTo(99_999);
    }

    @Test
    void characterDistributionIsRoughlyUniform() {
        Random random = new Random(42);
        Map<Character, Integer> counts = new HashMap<>();
        int samples = 62_000;
        String text = Base62Encoder.random(samples, random);
        for (char c : text.toCharArray()) {
            counts.merge(c, 1, Integer::sum);
        }
        assertThat(counts).hasSize(62);
        // Expected 1000 per character; allow generous statistical slack.
        assertThat(counts.values()).allSatisfy(count -> assertThat(count).isBetween(850, 1150));
    }
}
