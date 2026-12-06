package com.minerva.alpha.marketdata.provider;

import java.time.Duration;

import com.minerva.alpha.marketdata.MarketDataProperties;

/** Keeps calls to a provider under its limits by waiting before a call. */
@FunctionalInterface
public interface ProviderThrottle {

    /**
     * Blocks until a call to {@code provider} is allowed under {@code limits} for this {@code priority}.
     *
     * @throws com.minerva.alpha.common.error.UpstreamUnavailableException if that would take longer than {@code maxWait}
     */
    void acquire(String provider, MarketDataProperties.Provider limits, CallPriority priority, Duration maxWait);

    ProviderThrottle NONE = (provider, limits, priority, maxWait) -> {
    };
}
