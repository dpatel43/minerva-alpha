package com.minerva.alpha.signals.store;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.minerva.alpha.signals.scoring.Factor;
import com.minerva.alpha.signals.scoring.Part;
import com.minerva.alpha.signals.scoring.PartScore;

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
