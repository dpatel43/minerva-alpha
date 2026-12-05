package com.minerva.alpha.marketdata.ingest;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.marketdata.MarketDataProperties;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.provider.PriceHistoryProvider;
import com.minerva.alpha.marketdata.provider.ProviderAccessDeniedException;
import com.minerva.alpha.marketdata.provider.SymbolDirectory;
import com.minerva.alpha.marketdata.provider.SymbolInfo;
import com.minerva.alpha.marketdata.provider.massive.MassiveClient;
import com.minerva.alpha.marketdata.store.DailyBarStore;
import com.minerva.alpha.marketdata.store.SymbolStore;

/**
 * The ingestion jobs. {@link MarketDataScheduler} runs them on a schedule; tests call them directly. Every job is
 * safe to run again.
 */
@Service
public class MarketDataJobs {

    private static final Logger log = LoggerFactory.getLogger(MarketDataJobs.class);

    private final SymbolDirectory directory;
    private final PriceHistoryProvider prices;
    private final SymbolStore symbols;
    private final DailyBarStore bars;
    private final TrackedSymbolLoader loader;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final MarketDataProperties properties;
    private final Clock clock;

    MarketDataJobs(SymbolDirectory directory, PriceHistoryProvider prices, SymbolStore symbols, DailyBarStore bars,
            TrackedSymbolLoader loader, ApplicationEventPublisher events, TransactionTemplate tx,
            MarketDataProperties properties, Clock clock) {
        this.directory = directory;
        this.prices = prices;
        this.symbols = symbols;
        this.bars = bars;
        this.loader = loader;
        this.events = events;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
    }

    /** Refreshes the US symbol list and marks the starter symbols as tracked. */
    public void syncSymbols() {
        if (!directory.isConfigured()) {
            log.warn("Skipping symbol sync: no Massive API key");
            return;
        }
        Instant start = clock.instant();
        List<SymbolInfo> listed = directory.listUsStocks();
        if (listed.isEmpty()) {
            log.warn("Symbol sync returned no symbols; keeping the current list");
            return;
        }
        tx.executeWithoutResult(status -> {
            symbols.upsertAll(listed, start);
            int delisted = symbols.deactivateNotSeenSince(start);
            for (String ticker : properties.starterSymbols()) {
                symbols.markTracked(ticker, start);
            }
            log.info("Symbol sync: {} symbols, {} marked inactive", listed.size(), delisted);
        });
    }

    /**
     * Saves the bars of each trading day since the last stored one (at most {@code maxCatchUpDays}) for every
     * tracked symbol. One provider call per day, whatever the number of symbols.
     */
    public void ingestDailyBars() {
        if (!prices.isConfigured()) {
            log.warn("Skipping daily bars: no Massive API key");
            return;
        }
        Set<String> tracked = Set.copyOf(symbols.trackedTickers());
        if (tracked.isEmpty()) {
            return;
        }
        LocalDate today = loader.today();
        LocalDate day = bars.latestTradeDate().map(d -> d.plusDays(1)).orElse(today.minusDays(properties.maxCatchUpDays()));
        for (int done = 0; !day.isAfter(today) && done < properties.maxCatchUpDays(); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            done++;
            Map<String, DailyBar> market;
            try {
                market = prices.marketDay(day);
            } catch (ProviderAccessDeniedException e) {
                // E.g. the free plan doesn't serve today's bars yet.
                log.info("Daily bars for {} not available yet: {}", day, e.getMessage());
                return;
            }
            if (market.isEmpty()) {
                log.info("No bars for {} (holiday or not published yet)", day);
                continue;
            }
            List<DailyBar> ours = new ArrayList<>();
            market.forEach((ticker, bar) -> {
                if (tracked.contains(ticker)) {
                    ours.add(bar);
                }
            });
            LocalDate tradeDate = day;
            tx.executeWithoutResult(status -> {
                bars.upsert(ours, MassiveClient.SOURCE);
                if (!ours.isEmpty()) {
                    events.publishEvent(new DailyBarsIngested(tradeDate, tradeDate,
                            ours.stream().map(DailyBar::ticker).sorted().toList()));
                }
            });
            log.info("Saved {} daily bars for {}", ours.size(), day);
        }
    }

    /** Loads the price history of a few tracked symbols that don't have it yet. */
    /**
     * Loads the price history of a few tracked symbols that have none yet (such as the starter symbols), followed by
     * their profile, metrics and news, so they don't wait for the daily fundamentals and news jobs. A symbol whose
     * history fails is retried next run, and gets its other data then.
     */
    public void backfillHistory() {
        for (String ticker : symbols.trackedWithoutHistory(properties.backfillBatchSize())) {
            try {
                if (!loader.backfillHistory(ticker)) {
                    return; // no price provider configured
                }
            } catch (RuntimeException e) {
                log.warn("Couldn't load history for {}: {}", ticker, e.getMessage());
                continue;
            }
            TrackedSymbolLoader.runLogged("fundamentals", ticker, () -> loader.refreshFundamentals(ticker));
            TrackedSymbolLoader.runLogged("news", ticker, () -> loader.refreshNews(ticker));
        }
    }

    public void refreshFundamentals() {
        for (String ticker : symbols.trackedTickers()) {
            TrackedSymbolLoader.runLogged("fundamentals", ticker, () -> loader.refreshFundamentals(ticker));
        }
    }

    public void refreshNews() {
        for (String ticker : symbols.trackedTickers()) {
            TrackedSymbolLoader.runLogged("news", ticker, () -> loader.refreshNews(ticker));
        }
    }
}
