package com.minerva.alpha.common.market;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Current (intraday) prices for other modules, without depending on the market data module. Unlike
 * {@link MarketDataReader} this may call the quote provider: calls share the provider's per-minute limit and wait for
 * it like a background job, and answers are cached briefly.
 */
public interface LivePrices {

    /** Whether a quote provider is configured at all. */
    boolean isAvailable();

    /** The latest traded price, or empty if the provider has none or can't be reached. Never throws. */
    Optional<BigDecimal> currentPrice(String ticker);
}
