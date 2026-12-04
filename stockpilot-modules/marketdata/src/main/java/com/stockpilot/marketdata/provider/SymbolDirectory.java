package com.stockpilot.marketdata.provider;

import java.util.List;

/** The list of tradable US stocks. */
public interface SymbolDirectory {

    boolean isConfigured();

    List<SymbolInfo> listUsStocks();
}
