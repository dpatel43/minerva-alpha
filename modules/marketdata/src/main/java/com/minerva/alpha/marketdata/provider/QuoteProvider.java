package com.minerva.alpha.marketdata.provider;

import java.time.Duration;
import java.util.Optional;

/** Current prices. */
public interface QuoteProvider {

    boolean isConfigured();

    /** Empty if the provider has no quote for {@code ticker}. Waits only briefly for the call limit (a user waits). */
    Optional<Quote> quote(String ticker);

    /** Like {@link #quote(String)}, waiting up to {@code maxWait} for the call limit (background jobs). */
    Optional<Quote> quote(String ticker, Duration maxWait);
}
