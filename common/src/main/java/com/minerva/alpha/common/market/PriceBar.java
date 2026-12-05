package com.minerva.alpha.common.market;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One day's split-adjusted prices. {@code vwap} may be null. */
public record PriceBar(
        LocalDate date,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        BigDecimal vwap) {
}
