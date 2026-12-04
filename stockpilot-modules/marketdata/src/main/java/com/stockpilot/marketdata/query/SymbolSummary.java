package com.stockpilot.marketdata.query;

import com.stockpilot.marketdata.store.SymbolRow;

public record SymbolSummary(String ticker, String name, String exchange, String type, boolean tracked) {

    static SymbolSummary of(SymbolRow row) {
        return new SymbolSummary(row.ticker(), row.name(), row.exchange(), row.type(), row.tracked());
    }
}
