package com.minerva.alpha.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.market.Headline;
import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.marketdata.provider.KeyMetrics;
import com.minerva.alpha.marketdata.store.DailyBarStore;
import com.minerva.alpha.marketdata.store.FundamentalsStore;
import com.minerva.alpha.marketdata.store.NewsStore;
import com.minerva.alpha.marketdata.store.SymbolStore;

@Service
@Transactional(readOnly = true)
class MarketDataReaderService implements MarketDataReader {

    private final DailyBarStore bars;
    private final FundamentalsStore fundamentals;
    private final NewsStore news;
    private final SymbolStore symbols;

    MarketDataReaderService(DailyBarStore bars, FundamentalsStore fundamentals, NewsStore news, SymbolStore symbols) {
        this.bars = bars;
        this.fundamentals = fundamentals;
        this.news = news;
        this.symbols = symbols;
    }

    @Override
    public List<PriceBar> bars(String ticker, LocalDate from, LocalDate to) {
        return bars.bars(ticker, from, to).stream()
                .map(b -> new PriceBar(b.tradeDate(), b.open(), b.high(), b.low(), b.close(), b.volume(), b.vwap()))
                .toList();
    }

    @Override
    public Map<String, BigDecimal> fundamentals(String ticker) {
        Map<String, BigDecimal> result = new HashMap<>(fundamentals.rawMetrics(ticker));
        fundamentals.metrics(ticker).ifPresent(m -> putColumns(result, m));
        return result;
    }

    /** The stored columns, under Finnhub's names, for metrics the raw data doesn't have. */
    private static void putColumns(Map<String, BigDecimal> result, KeyMetrics m) {
        putIfAbsent(result, "peTTM", m.peTtm());
        putIfAbsent(result, "psTTM", m.psTtm());
        putIfAbsent(result, "pb", m.pb());
        putIfAbsent(result, "epsTTM", m.epsTtm());
        putIfAbsent(result, "revenueGrowthTTMYoy", m.revenueGrowthTtmYoy());
        putIfAbsent(result, "grossMarginTTM", m.grossMarginTtm());
        putIfAbsent(result, "netProfitMarginTTM", m.netMarginTtm());
        putIfAbsent(result, "roeTTM", m.roeTtm());
        putIfAbsent(result, "totalDebt/totalEquityQuarterly", m.debtToEquity());
        putIfAbsent(result, "currentDividendYieldTTM", m.dividendYield());
        putIfAbsent(result, "beta", m.beta());
        putIfAbsent(result, "52WeekHigh", m.high52w());
        putIfAbsent(result, "52WeekLow", m.low52w());
    }

    private static void putIfAbsent(Map<String, BigDecimal> map, String key, BigDecimal value) {
        if (value != null) {
            map.putIfAbsent(key, value);
        }
    }

    @Override
    public List<Headline> headlines(String ticker, Instant since) {
        return news.since(ticker, since).stream()
                .map(n -> new Headline(n.id(), n.headline(), n.summary(), n.publishedAt()))
                .toList();
    }

    @Override
    public List<String> trackedTickers() {
        return symbols.trackedTickers();
    }

    @Override
    public Optional<Company> company(String ticker) {
        return fundamentals.profile(ticker).map(p -> new Company(p.name(), p.industry()));
    }
}
