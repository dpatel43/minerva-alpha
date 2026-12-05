package com.minerva.alpha.common.event.market;

import java.time.Instant;

/** A symbol's company profile and key metrics were refreshed. */
public record FundamentalsUpdated(String ticker, Instant asOf) implements MarketEvent {

    @Override
    public String topic() {
        return MarketTopics.FUNDAMENTALS;
    }

    @Override
    public String key() {
        return ticker;
    }
}
