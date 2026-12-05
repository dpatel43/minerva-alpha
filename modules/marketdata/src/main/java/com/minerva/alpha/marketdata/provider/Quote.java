package com.minerva.alpha.marketdata.provider;

import java.math.BigDecimal;
import java.time.Instant;

/** Latest price. {@code timestamp} is the time of the last trade. */
public record Quote(
        String ticker,
        BigDecimal price,
        BigDecimal change,
        BigDecimal changePercent,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal previousClose,
        Instant timestamp) {
}
