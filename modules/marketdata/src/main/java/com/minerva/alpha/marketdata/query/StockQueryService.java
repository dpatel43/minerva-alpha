package com.minerva.alpha.marketdata.query;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.store.DailyBarStore;
import com.minerva.alpha.marketdata.store.FundamentalsStore;
import com.minerva.alpha.marketdata.store.NewsStore;
import com.minerva.alpha.marketdata.store.StoredNews;
import com.minerva.alpha.marketdata.store.SymbolRow;
import com.minerva.alpha.marketdata.store.SymbolStore;

/** Read-only access to stored market data. Never calls a provider. */
@Service
@Transactional(readOnly = true)
public class StockQueryService {

    private final SymbolStore symbols;
    private final DailyBarStore bars;
    private final FundamentalsStore fundamentals;
    private final NewsStore news;

    StockQueryService(SymbolStore symbols, DailyBarStore bars, FundamentalsStore fundamentals, NewsStore news) {
        this.symbols = symbols;
        this.bars = bars;
        this.fundamentals = fundamentals;
        this.news = news;
    }

    public List<SymbolSummary> search(String prefix, int limit) {
        return symbols.search(prefix, limit).stream().map(SymbolSummary::of).toList();
    }

    public StockOverview overview(String ticker) {
        SymbolRow symbol = require(ticker);
        return new StockOverview(SymbolSummary.of(symbol), fundamentals.profile(ticker).orElse(null),
                fundamentals.metrics(ticker).orElse(null), latestChanges(List.of(ticker)).get(ticker));
    }

    public List<DailyBar> bars(String ticker, LocalDate from, LocalDate to) {
        require(ticker);
        return bars.bars(ticker, from, to);
    }

    public List<StoredNews> news(String ticker, int limit) {
        require(ticker);
        return news.recent(ticker, limit);
    }

    public Map<String, SymbolSummary> summaries(Collection<String> tickers) {
        Map<String, SymbolSummary> result = new HashMap<>();
        symbols.findAll(tickers).forEach(row -> result.put(row.ticker(), SymbolSummary.of(row)));
        return result;
    }

    /** Latest close and its change from the previous close, by ticker. Tickers without bars are missing. */
    public Map<String, StockOverview.PriceChange> latestChanges(Collection<String> tickers) {
        Map<String, StockOverview.PriceChange> result = new HashMap<>();
        bars.latestTwo(tickers).forEach((ticker, lastTwo) -> {
            DailyBar latest = lastTwo.getFirst();
            BigDecimal previous = lastTwo.size() > 1 ? lastTwo.get(1).close() : null;
            BigDecimal change = previous == null ? null : latest.close().subtract(previous);
            BigDecimal percent = change == null || previous.signum() == 0 ? null
                    : change.multiply(BigDecimal.valueOf(100)).divide(previous, 4, RoundingMode.HALF_UP);
            result.put(ticker, new StockOverview.PriceChange(latest, previous, change, percent));
        });
        return result;
    }

    public void requireExists(String ticker) {
        require(ticker);
    }

    private SymbolRow require(String ticker) {
        return symbols.find(ticker).orElseThrow(() -> new NotFoundException("Unknown symbol: " + ticker));
    }
}
