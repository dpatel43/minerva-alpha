package com.minerva.alpha.marketdata.ingest;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.event.market.MarketTopics;
import com.minerva.alpha.common.event.market.SymbolTracked;

/** Loads a symbol's data as soon as someone starts tracking it, instead of waiting for the next scheduled run. */
@Component
class SymbolTrackedListener {

    private final TrackedSymbolLoader loader;

    SymbolTrackedListener(TrackedSymbolLoader loader) {
        this.loader = loader;
    }

    /** {@link TrackedSymbolLoader#loadNewSymbol} logs failures instead of throwing, so records aren't redelivered. */
    @KafkaListener(topics = MarketTopics.SYMBOL_TRACKED, groupId = "minerva-alpha-marketdata")
    void onSymbolTracked(SymbolTracked event) {
        loader.loadNewSymbol(event.ticker());
    }
}
