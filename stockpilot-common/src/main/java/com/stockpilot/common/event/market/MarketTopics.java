package com.stockpilot.common.event.market;

import java.util.List;

/** Kafka topic names. All start with {@code stockpilot.} because the local broker is shared with other apps. */
public final class MarketTopics {

    public static final String DAILY_BARS = "stockpilot.marketdata.daily-bars";
    public static final String FUNDAMENTALS = "stockpilot.marketdata.fundamentals";
    public static final String NEWS = "stockpilot.marketdata.news";
    public static final String SYMBOL_TRACKED = "stockpilot.marketdata.symbol-tracked";
    public static final String SIGNAL_SCORES = "stockpilot.signals.scores";

    public static final List<String> ALL = List.of(DAILY_BARS, FUNDAMENTALS, NEWS, SYMBOL_TRACKED, SIGNAL_SCORES);

    private MarketTopics() {
    }
}
