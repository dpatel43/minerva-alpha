package com.minerva.alpha.common.event.market;

import java.time.LocalDate;
import java.util.List;

/**
 * Daily price bars from {@code from} to {@code to} were saved for {@code tickers}: one market day for every tracked
 * symbol, or a history backfill for one symbol.
 */
public record DailyBarsIngested(LocalDate from, LocalDate to, List<String> tickers) implements MarketEvent {

    @Override
    public String topic() {
        return MarketTopics.DAILY_BARS;
    }

    @Override
    public String key() {
        return tickers.size() == 1 ? tickers.getFirst() : to.toString();
    }
}
