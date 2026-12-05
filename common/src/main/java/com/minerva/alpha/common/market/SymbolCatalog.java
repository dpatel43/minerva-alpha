package com.minerva.alpha.common.market;

/**
 * Lets modules check and track symbols without depending on the market data module directly.
 */
public interface SymbolCatalog {

    /** Whether {@code ticker} is a known, active symbol. */
    boolean exists(String ticker);

    /**
     * Starts collecting prices, fundamentals and news for {@code ticker}. Does nothing if it's already tracked.
     * Call inside the caller's transaction; the {@code SymbolTracked} event goes out after it commits.
     */
    void track(String ticker);
}
