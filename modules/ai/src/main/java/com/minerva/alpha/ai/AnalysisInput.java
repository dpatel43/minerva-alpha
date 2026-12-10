package com.minerva.alpha.ai;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.minerva.alpha.common.signal.ScoreLookup.ScoreBreakdown;

/**
 * Everything one analysis is written from. Optional parts are null (or empty) when not stored.
 *
 * @param figures   key figures by display name, in display order
 * @param lastClose latest daily close and its date; {@code change1m} / {@code change1y} in percent
 */
record AnalysisInput(
        ScoreBreakdown score,
        String companyName,
        String industry,
        Map<String, BigDecimal> figures,
        BigDecimal lastClose,
        LocalDate lastCloseDate,
        BigDecimal change1m,
        BigDecimal change1y,
        List<News> headlines) {

    record News(Instant publishedAt, String headline) {
    }
}
