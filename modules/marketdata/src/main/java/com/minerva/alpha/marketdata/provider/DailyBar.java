package com.minerva.alpha.marketdata.provider;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One day's split-adjusted prices for a symbol. {@code vwap} may be null. */
public record DailyBar(
        String ticker,
        LocalDate tradeDate,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        BigDecimal vwap) {
}
