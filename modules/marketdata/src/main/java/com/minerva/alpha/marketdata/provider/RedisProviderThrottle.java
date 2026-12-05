package com.minerva.alpha.marketdata.provider;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.infrastructure.redis.RateLimiter;

/** Shares each provider's limit across all app instances through the Redis {@link RateLimiter}. */
@Component
class RedisProviderThrottle implements ProviderThrottle {

    private static final Logger log = LoggerFactory.getLogger(RedisProviderThrottle.class);
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final RateLimiter rateLimiter;
    private final Clock clock;

    RedisProviderThrottle(RateLimiter rateLimiter, Clock clock) {
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Override
    public void acquire(String provider, int callsPerMinute, Duration maxWait) {
        Instant deadline = clock.instant().plus(maxWait);
        while (true) {
            RateLimiter.Decision decision = rateLimiter.tryAcquire("provider:" + provider, callsPerMinute, WINDOW);
            if (decision.allowed()) {
                return;
            }
            Duration wait = decision.retryAfter().plusMillis(50);
            if (clock.instant().plus(wait).isAfter(deadline)) {
                throw new UpstreamUnavailableException(provider + " call limit reached");
            }
            log.debug("{} call limit reached, waiting {} ms", provider, wait.toMillis());
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UpstreamUnavailableException("Interrupted while waiting for " + provider, e);
            }
        }
    }
}
