package com.minerva.alpha.common.signal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lets modules read the latest opportunity scores without depending on the signals module. */
public interface ScoreLookup {

    /** Latest score total (0 to 100) and label per ticker; tickers without a score are left out. */
    Map<String, LatestScore> latest(Collection<String> tickers);

    record LatestScore(BigDecimal total, String label) {
    }

    /** The latest score with its parts and factors (the plain-English reasons), e.g. for the AI explanation. */
    Optional<ScoreBreakdown> breakdown(String ticker);

    /** Dates of the latest scores per ticker; tickers without a score are left out. */
    Map<String, LocalDate> latestDates(Collection<String> tickers);

    record ScoreBreakdown(
            String ticker,
            LocalDate asOfDate,
            String modelVersion,
            BigDecimal total,
            String label,
            List<PartLine> parts,
            List<FactorLine> factors) {
    }

    /** A part (technical, fundamental, momentum, sentiment); {@code score} is null when too little data. */
    record PartLine(String part, Double score, int maxPoints) {
    }

    /** One scored input; {@code direction} is POSITIVE, NEUTRAL or NEGATIVE. */
    record FactorLine(String part, String name, double points, double maxPoints, String direction, String reason) {
    }
}
