package com.minerva.alpha.marketdata.ingest;

import java.time.Instant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.minerva.alpha.marketdata.store.SymbolStore;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Runs {@link MarketDataJobs} on schedule (US Eastern time). ShedLock makes sure only one app instance runs each job
 * (set up in the app's {@code SchedulingConfiguration}). Turned off with
 * {@code minerva-alpha.marketdata.scheduling.enabled=false} (tests).
 */
@Component
@ConditionalOnBooleanProperty(name = "minerva-alpha.marketdata.scheduling.enabled", matchIfMissing = true)
class MarketDataScheduler {

    private static final String ZONE = "${minerva-alpha.marketdata.market-zone:America/New_York}";

    private final MarketDataJobs jobs;
    private final SymbolStore symbols;

    MarketDataScheduler(MarketDataJobs jobs, SymbolStore symbols) {
        this.jobs = jobs;
        this.symbols = symbols;
    }

    /** First start: load the symbol list now instead of waiting for tomorrow morning. */
    @EventListener(ApplicationReadyEvent.class)
    void loadSymbolsIfEmpty(ApplicationReadyEvent event) {
        if (symbols.count() == 0) {
            event.getApplicationContext().getBean(TaskScheduler.class).schedule(jobs::syncSymbols, Instant.now());
        }
    }

    @Scheduled(cron = "${minerva-alpha.marketdata.scheduling.symbols-cron:0 0 6 * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-symbols")
    void syncSymbols() {
        jobs.syncSymbols();
    }

    @Scheduled(cron = "${minerva-alpha.marketdata.scheduling.daily-bars-cron:0 30 18 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "marketdata-daily-bars")
    void ingestDailyBars() {
        jobs.ingestDailyBars();
    }

    @Scheduled(cron = "${minerva-alpha.marketdata.scheduling.backfill-cron:0 */5 * * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-backfill")
    void backfillHistory() {
        jobs.backfillHistory();
    }

    @Scheduled(cron = "${minerva-alpha.marketdata.scheduling.fundamentals-cron:0 0 7 * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-fundamentals")
    void refreshFundamentals() {
        jobs.refreshFundamentals();
    }

    @Scheduled(cron = "${minerva-alpha.marketdata.scheduling.news-cron:0 */30 9-17 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "marketdata-news")
    void refreshNews() {
        jobs.refreshNews();
    }
}
