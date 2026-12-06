package com.minerva.alpha.marketdata.provider;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.infrastructure.redis.TokenBucket;
import com.minerva.alpha.marketdata.MarketDataProperties;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Shares each provider's limits across all app instances through Redis {@link TokenBucket}s: one bucket for all
 * calls ({@code calls-per-minute}, {@code burst}) and, when {@code background-calls-per-minute} is smaller, a second
 * one that background calls must also pass, so part of the limit is always left for users' requests.
 *
 * <p>Metrics: {@code provider_throttle_waits_total} (a call had to wait) and {@code provider_throttle_refused_total}
 * (it gave up after its max wait), both tagged {@code provider} and {@code priority}.
 */
@Component
class RedisProviderThrottle implements ProviderThrottle {

    private static final Logger log = LoggerFactory.getLogger(RedisProviderThrottle.class);
    private static final Duration MARGIN = Duration.ofMillis(20);

    private final TokenBucket buckets;
    private final MeterRegistry meters;
    private final Clock clock;

    RedisProviderThrottle(TokenBucket buckets, MeterRegistry meters, Clock clock) {
        this.buckets = buckets;
        this.meters = meters;
        this.clock = clock;
    }

    @Override
    public void acquire(String provider, MarketDataProperties.Provider limits, CallPriority priority,
            Duration maxWait) {
        Instant deadline = clock.instant().plus(maxWait);
        if (priority == CallPriority.BACKGROUND && limits.reservesForInteractive()) {
            int share = limits.backgroundLimit();
            take(provider, priority, "provider:" + provider + ":background", share, Math.min(limits.burst(), share),
                    deadline);
        }
        take(provider, priority, "provider:" + provider, limits.callsPerMinute(), limits.burst(), deadline);
    }

    private void take(String provider, CallPriority priority, String bucket, int perMinute, int burst,
            Instant deadline) {
        boolean waited = false;
        while (true) {
            Duration wait = buckets.tryTake(bucket, perMinute, burst);
            if (wait.isZero()) {
                return;
            }
            wait = wait.plus(MARGIN);
            if (clock.instant().plus(wait).isAfter(deadline)) {
                count("provider.throttle.refused", provider, priority);
                throw new UpstreamUnavailableException(provider + " call limit reached");
            }
            if (!waited) {
                count("provider.throttle.waits", provider, priority);
                waited = true;
            }
            log.debug("{} call limit reached ({}), waiting {} ms", provider, bucket, wait.toMillis());
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UpstreamUnavailableException("Interrupted while waiting for " + provider, e);
            }
        }
    }

    private void count(String name, String provider, CallPriority priority) {
        meters.counter(name, "provider", provider, "priority", priority.name().toLowerCase()).increment();
    }
}
