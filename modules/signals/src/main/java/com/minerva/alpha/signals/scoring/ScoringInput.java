package com.minerva.alpha.signals.scoring;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.minerva.alpha.common.market.Headline;
import com.minerva.alpha.common.market.PriceBar;

/**
 * Everything the model scores, as of the last bar. {@code fundamentals} or {@code headlines} null means "don't score
 * that part" (backtests have no point-in-time fundamentals or news); empty means "scored, but no data".
 *
 * @param bars      the stock's daily bars up to the scoring day, oldest first
 * @param benchmark the market benchmark's (SPY) bars over the same period; may be empty
 * @param now       for weighting news by age
 */
public record ScoringInput(
        String ticker,
        List<PriceBar> bars,
        List<PriceBar> benchmark,
        Map<String, BigDecimal> fundamentals,
        List<Headline> headlines,
        Instant now) {
}
