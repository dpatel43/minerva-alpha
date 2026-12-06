package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.infrastructure.redis.TokenBucket;
import com.minerva.alpha.marketdata.MarketDataProperties;
import com.minerva.alpha.marketdata.provider.CallPriority;
import com.minerva.alpha.marketdata.provider.ProviderThrottle;

import io.micrometer.core.instrument.MeterRegistry;

/** The provider call limits in Redis: token bucket and the background share. */
class ProviderThrottleIT extends IntegrationTest {

    @Autowired
    TokenBucket buckets;

    @Autowired
    ProviderThrottle throttle;

    @Autowired
    MeterRegistry meters;

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    private static MarketDataProperties.Provider limits(int perMinute, int burst, Integer background) {
        return new MarketDataProperties.Provider(null, null, perMinute, burst, background, Duration.ZERO,
                Duration.ZERO);
    }

    @Test
    void allowsTheBurstThenSpacesCallsEvenly() {
        String key = unique("bucket");
        for (int i = 0; i < 3; i++) {
            assertThat(buckets.tryTake(key, 60, 3)).as("call %d", i + 1).isZero();
        }
        // 60 a minute is one a second
        assertThat(buckets.tryTake(key, 60, 3)).isBetween(Duration.ofMillis(900), Duration.ofMillis(1000));
    }

    @Test
    void refillsOverTime() throws InterruptedException {
        String key = unique("bucket");
        assertThat(buckets.tryTake(key, 6000, 1)).isZero(); // 100 a second
        assertThat(buckets.tryTake(key, 6000, 1)).isPositive();
        Thread.sleep(30);
        assertThat(buckets.tryTake(key, 6000, 1)).isZero();
    }

    @Test
    void backgroundJobsLeaveTheRestOfTheLimitForUsers() {
        String provider = unique("prov");
        MarketDataProperties.Provider limits = limits(60, 5, 1);
        double refusedBefore = refused(provider);

        throttle.acquire(provider, limits, CallPriority.BACKGROUND, Duration.ZERO);
        assertThatThrownBy(() -> throttle.acquire(provider, limits, CallPriority.BACKGROUND, Duration.ZERO))
                .as("background share used up").isInstanceOf(UpstreamUnavailableException.class);

        for (int i = 0; i < 4; i++) {
            throttle.acquire(provider, limits, CallPriority.INTERACTIVE, Duration.ZERO);
        }
        assertThatThrownBy(() -> throttle.acquire(provider, limits, CallPriority.INTERACTIVE, Duration.ZERO))
                .as("whole burst used up").isInstanceOf(UpstreamUnavailableException.class);
        assertThat(refused(provider)).isEqualTo(refusedBefore + 1);
    }

    @Test
    void withoutABackgroundShareJobsMayUseTheWholeLimit() {
        String provider = unique("prov");
        MarketDataProperties.Provider limits = limits(60, 3, null);
        for (int i = 0; i < 3; i++) {
            throttle.acquire(provider, limits, CallPriority.BACKGROUND, Duration.ZERO);
        }
        assertThatThrownBy(() -> throttle.acquire(provider, limits, CallPriority.BACKGROUND, Duration.ZERO))
                .isInstanceOf(UpstreamUnavailableException.class);
    }

    @Test
    void waitsForATokenWithinTheMaxWait() {
        String provider = unique("prov");
        MarketDataProperties.Provider limits = limits(600, 1, null); // one every 100 ms
        throttle.acquire(provider, limits, CallPriority.INTERACTIVE, Duration.ZERO);
        long start = System.nanoTime();
        throttle.acquire(provider, limits, CallPriority.INTERACTIVE, Duration.ofSeconds(1));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofMillis(50), Duration.ofMillis(500));
    }

    private double refused(String provider) {
        var counter = meters.find("provider.throttle.refused").tag("provider", provider).tag("priority", "interactive")
                .counter();
        return counter == null ? 0 : counter.count();
    }
}
