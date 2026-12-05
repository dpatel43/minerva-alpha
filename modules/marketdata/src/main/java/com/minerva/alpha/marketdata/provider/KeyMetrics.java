package com.minerva.alpha.marketdata.provider;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Key financial figures (TTM = trailing twelve months; growth, margins, ROE and yield in percent). Any value may be
 * null. {@code raw} holds every metric the provider returned.
 */
public record KeyMetrics(
        String ticker,
        BigDecimal peTtm,
        BigDecimal psTtm,
        BigDecimal pb,
        BigDecimal epsTtm,
        BigDecimal revenueGrowthTtmYoy,
        BigDecimal grossMarginTtm,
        BigDecimal netMarginTtm,
        BigDecimal roeTtm,
        BigDecimal debtToEquity,
        BigDecimal dividendYield,
        BigDecimal beta,
        BigDecimal high52w,
        BigDecimal low52w,
        Map<String, Object> raw) {
}
