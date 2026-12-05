package com.minerva.alpha.common.event.market;

import java.util.List;

/** Kafka topic names. All start with {@code minerva-alpha.} because the local broker is shared with other apps. */
public final class MarketTopics {

    public static final String DAILY_BARS = "minerva-alpha.marketdata.daily-bars";
    public static final String FUNDAMENTALS = "minerva-alpha.marketdata.fundamentals";
    public static final String NEWS = "minerva-alpha.marketdata.news";
    public static final String SYMBOL_TRACKED = "minerva-alpha.marketdata.symbol-tracked";
    public static final String SIGNAL_SCORES = "minerva-alpha.signals.scores";

    public static final List<String> ALL = List.of(DAILY_BARS, FUNDAMENTALS, NEWS, SYMBOL_TRACKED, SIGNAL_SCORES);

    private MarketTopics() {
    }
}
