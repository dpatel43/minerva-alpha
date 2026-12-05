package com.minerva.alpha.marketdata.provider;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Company details. Money amounts are in millions of {@code currency}. */
public record CompanyProfile(
        String ticker,
        String name,
        String country,
        String industry,
        String exchange,
        String currency,
        BigDecimal marketCapMillions,
        BigDecimal sharesOutstandingMillions,
        LocalDate ipoDate,
        String logoUrl,
        String webUrl) {
}
