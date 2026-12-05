package com.minerva.alpha.marketdata.store;

import java.time.LocalDate;

public record SymbolRow(
        String ticker,
        String name,
        String exchange,
        String type,
        String currency,
        boolean active,
        boolean tracked,
        LocalDate historyLoadedThrough) {
}
