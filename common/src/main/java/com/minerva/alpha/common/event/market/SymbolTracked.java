package com.minerva.alpha.common.event.market;

/** A symbol started being tracked (e.g. a user added it to a watchlist), so its data should be loaded now. */
public record SymbolTracked(String ticker) implements MarketEvent {

    @Override
    public String topic() {
        return MarketTopics.SYMBOL_TRACKED;
    }

    @Override
    public String key() {
        return ticker;
    }
}
