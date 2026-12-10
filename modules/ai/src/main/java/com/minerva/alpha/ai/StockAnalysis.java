package com.minerva.alpha.ai;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * An AI explanation of a stock's score, as the app shows it.
 *
 * @param asOfDate    the date of the score it explains
 * @param usedToday   analyses the user has opened today, this one included (opening the same stock again is free)
 * @param dailyLimit  analyses the plan allows a day; null when unlimited
 */
public record StockAnalysis(
        String ticker,
        LocalDate asOfDate,
        BigDecimal scoreTotal,
        String scoreLabel,
        String summary,
        List<String> strengths,
        List<String> risks,
        List<String> newsTakeaways,
        String model,
        Instant generatedAt,
        int usedToday,
        Integer dailyLimit,
        String disclaimer) {

    public static final String DISCLAIMER = "Written by AI from the score's data. It can be wrong. "
            + "Informational only, based on past data. Not investment advice.";
}
