package com.minerva.alpha.marketdata.ingest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.common.event.market.FundamentalsUpdated;
import com.minerva.alpha.common.event.market.NewsArticlesIngested;
import com.minerva.alpha.marketdata.MarketDataProperties;
import com.minerva.alpha.marketdata.provider.CompanyProfile;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.provider.FundamentalsProvider;
import com.minerva.alpha.marketdata.provider.KeyMetrics;
import com.minerva.alpha.marketdata.provider.NewsArticle;
import com.minerva.alpha.marketdata.provider.NewsProvider;
import com.minerva.alpha.marketdata.provider.PriceHistoryProvider;
import com.minerva.alpha.marketdata.provider.finnhub.FinnhubClient;
import com.minerva.alpha.marketdata.provider.massive.MassiveClient;
import com.minerva.alpha.marketdata.store.DailyBarStore;
import com.minerva.alpha.marketdata.store.FundamentalsStore;
import com.minerva.alpha.marketdata.store.NewsStore;
import com.minerva.alpha.marketdata.store.SymbolStore;

/**
 * Loads one symbol's data. Provider calls happen outside database transactions (they can wait for call limits);
 * each save and its event run in a short transaction, so the event goes to Kafka only after the data is committed.
 */
@Service
public class TrackedSymbolLoader {

    private static final Logger log = LoggerFactory.getLogger(TrackedSymbolLoader.class);

    private final PriceHistoryProvider prices;
    private final FundamentalsProvider fundamentals;
    private final NewsProvider news;
    private final SymbolStore symbols;
    private final DailyBarStore bars;
    private final FundamentalsStore fundamentalsStore;
    private final NewsStore newsStore;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final MarketDataProperties properties;
    private final Clock clock;

    TrackedSymbolLoader(PriceHistoryProvider prices, FundamentalsProvider fundamentals, NewsProvider news,
            SymbolStore symbols, DailyBarStore bars, FundamentalsStore fundamentalsStore, NewsStore newsStore,
            ApplicationEventPublisher events, TransactionTemplate tx, MarketDataProperties properties, Clock clock) {
        this.prices = prices;
        this.fundamentals = fundamentals;
        this.news = news;
        this.symbols = symbols;
        this.bars = bars;
        this.fundamentalsStore = fundamentalsStore;
        this.newsStore = newsStore;
        this.events = events;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
    }

    /** Everything for a symbol that just started being tracked. Each part's failure is logged, not thrown. */
    public void loadNewSymbol(String ticker) {
        log.info("Loading data for newly tracked symbol {}", ticker);
        if (symbols.find(ticker).map(s -> s.historyLoadedThrough() == null).orElse(false)) {
            runLogged("history", ticker, () -> backfillHistory(ticker));
        }
        runLogged("fundamentals", ticker, () -> refreshFundamentals(ticker));
        runLogged("news", ticker, () -> refreshNews(ticker));
    }

    /**
     * Saves {@code historyYears} of daily bars (one provider call) and marks the history as loaded.
     *
     * @return false when no price provider is configured, so nothing was loaded
     */
    public boolean backfillHistory(String ticker) {
        if (!prices.isConfigured()) {
            return false;
        }
        LocalDate today = today();
        LocalDate from = today.minusYears(properties.historyYears());
        List<DailyBar> history = prices.dailyBars(ticker, from, today);
        tx.executeWithoutResult(status -> {
            bars.upsert(history, MassiveClient.SOURCE);
            symbols.historyLoaded(ticker, today);
            if (!history.isEmpty()) {
                events.publishEvent(new DailyBarsIngested(history.getFirst().tradeDate(),
                        history.getLast().tradeDate(), List.of(ticker)));
            }
        });
        log.info("Loaded {} daily bars for {}", history.size(), ticker);
        return true;
    }

    public void refreshFundamentals(String ticker) {
        if (!fundamentals.isConfigured()) {
            return;
        }
        CompanyProfile profile = fundamentals.profile(ticker).orElse(null);
        KeyMetrics metrics = fundamentals.metrics(ticker).orElse(null);
        if (profile == null && metrics == null) {
            log.debug("No fundamentals for {}", ticker);
            return;
        }
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            if (profile != null) {
                fundamentalsStore.upsertProfile(profile, now);
            }
            if (metrics != null) {
                fundamentalsStore.upsertMetrics(metrics, now);
            }
            events.publishEvent(new FundamentalsUpdated(ticker, now));
        });
    }

    public void refreshNews(String ticker) {
        if (!news.isConfigured()) {
            return;
        }
        LocalDate today = today();
        List<NewsArticle> articles = news.companyNews(ticker, today.minusDays(properties.newsLookbackDays()), today);
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            List<Long> ids = newsStore.insertNew(ticker, FinnhubClient.SOURCE, articles, now);
            if (!ids.isEmpty()) {
                events.publishEvent(new NewsArticlesIngested(ticker, ids));
                log.debug("Saved {} new articles for {}", ids.size(), ticker);
            }
        });
    }

    LocalDate today() {
        return LocalDate.now(clock.withZone(properties.marketZone()));
    }

    static void runLogged(String what, String ticker, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("Couldn't load {} for {}: {}", what, ticker, e.getMessage());
        }
    }
}
