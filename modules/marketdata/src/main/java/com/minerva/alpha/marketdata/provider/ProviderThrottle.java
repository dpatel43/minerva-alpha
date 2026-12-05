package com.minerva.alpha.marketdata.provider;

import java.time.Duration;

/** Keeps calls to a provider under its per-minute limit by waiting before a call. */
@FunctionalInterface
public interface ProviderThrottle {

    /**
     * Blocks until a call to {@code provider} is allowed.
     *
     * @throws com.minerva.alpha.common.error.UpstreamUnavailableException if that would take longer than {@code maxWait}
     */
    void acquire(String provider, int callsPerMinute, Duration maxWait);

    ProviderThrottle NONE = (provider, callsPerMinute, maxWait) -> {
    };
}
