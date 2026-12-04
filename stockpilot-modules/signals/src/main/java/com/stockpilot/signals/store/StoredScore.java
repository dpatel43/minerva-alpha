package com.stockpilot.signals.store;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.stockpilot.signals.scoring.Factor;
import com.stockpilot.signals.scoring.Part;
import com.stockpilot.signals.scoring.PartScore;

/** A saved score. */
public record StoredScore(
        String ticker,
        LocalDate asOfDate,
        String modelVersion,
        double total,
        String label,
        Map<Part, PartScore> parts,
        List<Factor> factors,
        Double volatilityPercent,
        Instant computedAt) {
}
