package com.minerva.alpha.marketdata.provider;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** End-of-day price bars. */
public interface PriceHistoryProvider {

    boolean isConfigured();

    /** Bars for one symbol, oldest first. Empty if there are none. */
    List<DailyBar> dailyBars(String ticker, LocalDate from, LocalDate to);

    /** One day's bar for every US stock, by ticker. Empty on market holidays or before the day is published. */
    Map<String, DailyBar> marketDay(LocalDate date);
}
