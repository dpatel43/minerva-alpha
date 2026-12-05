package com.minerva.alpha.signals.scoring;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * A stock's opportunity score as of a trading day. {@code total} (0–100) is scaled from the parts that were scored.
 * When {@code total} is null, {@code unavailableReason} says why.
 */
public record SignalScore(
        String ticker,
        LocalDate asOfDate,
        String modelVersion,
        Double total,
        String label,
        Map<Part, PartScore> parts,
        List<Factor> factors,
        Double volatilityPercent,
        String unavailableReason) {

    public static final String DISCLAIMER = "Informational only, based on past data. Not investment advice.";

    public boolean available() {
        return total != null;
    }

    public static String labelFor(double total) {
        if (total >= 75) {
            return "STRONG_BULLISH_SETUP";
        }
        if (total >= 60) {
            return "BULLISH";
        }
        if (total >= 40) {
            return "NEUTRAL";
        }
        if (total >= 25) {
            return "BEARISH";
        }
        return "STRONG_BEARISH";
    }
}
