package com.minerva.alpha.common.event.market;

import java.util.List;

/** New news articles were saved for a symbol. */
public record NewsArticlesIngested(String ticker, List<Long> articleIds) implements MarketEvent {

    @Override
    public String topic() {
        return MarketTopics.NEWS;
    }

    @Override
    public String key() {
        return ticker;
    }
}
