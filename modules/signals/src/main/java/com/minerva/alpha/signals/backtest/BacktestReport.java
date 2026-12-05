package com.minerva.alpha.signals.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Results per score bucket, for the in-sample (first 70% of days) and out-of-sample (last 30%) periods. Returns are
 * net of costs and slippage; "excess" is the return minus SPY's over the same days.
 */
public record BacktestReport(
        String modelVersion,
        String scoredParts,
        int symbols,
        Period inSample,
        Period outOfSample) {

    public record Period(LocalDate from, LocalDate to, Map<Integer, List<Bucket>> byHoldDays) {
    }

    /** Return figures are percentages. {@code hitRate} is the share of signals that beat SPY (0–1). */
    public record Bucket(
            String scoreRange,
            int signals,
            Double averageReturn,
            Double medianReturn,
            Double averageExcessReturn,
            Double hitRate,
            Double worstReturn) {
    }
}
