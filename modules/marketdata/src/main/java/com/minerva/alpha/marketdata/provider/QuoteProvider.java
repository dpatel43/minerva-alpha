package com.minerva.alpha.marketdata.provider;

import java.util.Optional;

/** Current prices. */
public interface QuoteProvider {

    boolean isConfigured();

    /** Empty if the provider has no quote for {@code ticker}. */
    Optional<Quote> quote(String ticker);
}
