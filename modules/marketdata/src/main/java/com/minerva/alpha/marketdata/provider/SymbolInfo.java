package com.minerva.alpha.marketdata.provider;

/** A listed symbol. {@code exchange} is the MIC (e.g. XNAS), {@code type} the provider's code (CS, ETF, ...). */
public record SymbolInfo(String ticker, String name, String exchange, String type, String currency) {
}
