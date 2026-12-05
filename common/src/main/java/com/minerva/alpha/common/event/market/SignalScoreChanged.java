package com.minerva.alpha.common.event.market;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A symbol's opportunity score changed noticeably (new label, or the total moved by 5 or more). The previous values
 * are null for a symbol's first score.
 */
public record SignalScoreChanged(
        String ticker,
        LocalDate asOfDate,
        BigDecimal total,
        BigDecimal previousTotal,
        String label,
        String previousLabel) implements MarketEvent {

    @Override
    public String topic() {
        return MarketTopics.SIGNAL_SCORES;
    }

    @Override
    public String key() {
        return ticker;
    }
}
