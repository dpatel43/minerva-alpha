package com.minerva.alpha.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class ProviderLimitsTest {

    private static MarketDataProperties.Provider limits(int perMinute, int burst, Integer background) {
        return new MarketDataProperties.Provider(null, null, perMinute, burst, background, Duration.ofSeconds(3),
                Duration.ofMinutes(10));
    }

    @Test
    void backgroundShareDefaultsToTheWholeLimit() {
        assertThat(limits(50, 10, null).backgroundLimit()).isEqualTo(50);
        assertThat(limits(50, 10, null).reservesForInteractive()).isFalse();
        assertThat(limits(50, 10, 40).backgroundLimit()).isEqualTo(40);
        assertThat(limits(50, 10, 40).reservesForInteractive()).isTrue();
        assertThat(limits(50, 10, 50).reservesForInteractive()).isFalse();
    }

    @Test
    void rejectsLimitsThatMakeNoSense() {
        assertThatThrownBy(() -> limits(0, 10, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limits(50, 0, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limits(50, 10, 60)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and calls-per-minute (50)");
        assertThatThrownBy(() -> limits(50, 10, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
