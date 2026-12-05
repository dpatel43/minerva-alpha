package com.minerva.alpha.marketdata.query;

import java.math.BigDecimal;

import com.minerva.alpha.marketdata.provider.CompanyProfile;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.provider.KeyMetrics;

/** What is stored about a symbol. Profile, metrics and latest bar are null until they have been loaded. */
public record StockOverview(SymbolSummary symbol, CompanyProfile profile, KeyMetrics metrics, PriceChange latest) {

    public record PriceChange(DailyBar bar, BigDecimal previousClose, BigDecimal change,
            BigDecimal changePercent) {
    }
}
