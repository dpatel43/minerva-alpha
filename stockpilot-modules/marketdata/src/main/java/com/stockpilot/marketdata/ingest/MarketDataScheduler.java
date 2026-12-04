package com.stockpilot.marketdata.ingest;

import java.time.Instant;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.stockpilot.marketdata.store.SymbolStore;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Runs {@link MarketDataJobs} on schedule (US Eastern time). ShedLock makes sure only one app instance runs each job.
 * Turned off with {@code stockpilot.marketdata.scheduling.enabled=false} (tests).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "stockpilot.marketdata.scheduling.enabled", matchIfMissing = true)
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT1H")
class MarketDataScheduler {

    private static final String ZONE = "${stockpilot.marketdata.market-zone:America/New_York}";

    private final MarketDataJobs jobs;
    private final SymbolStore symbols;

    MarketDataScheduler(MarketDataJobs jobs, SymbolStore symbols) {
        this.jobs = jobs;
        this.symbols = symbols;
    }

    @Bean
    static LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }

    /** First start: load the symbol list now instead of waiting for tomorrow morning. */
    @EventListener(ApplicationReadyEvent.class)
    void loadSymbolsIfEmpty(ApplicationReadyEvent event) {
        if (symbols.count() == 0) {
            event.getApplicationContext().getBean(TaskScheduler.class).schedule(jobs::syncSymbols, Instant.now());
        }
    }

    @Scheduled(cron = "${stockpilot.marketdata.scheduling.symbols-cron:0 0 6 * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-symbols")
    void syncSymbols() {
        jobs.syncSymbols();
    }

    @Scheduled(cron = "${stockpilot.marketdata.scheduling.daily-bars-cron:0 30 18 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "marketdata-daily-bars")
    void ingestDailyBars() {
        jobs.ingestDailyBars();
    }

    @Scheduled(cron = "${stockpilot.marketdata.scheduling.backfill-cron:0 */5 * * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-backfill")
    void backfillHistory() {
        jobs.backfillHistory();
    }

    @Scheduled(cron = "${stockpilot.marketdata.scheduling.fundamentals-cron:0 0 7 * * *}", zone = ZONE)
    @SchedulerLock(name = "marketdata-fundamentals")
    void refreshFundamentals() {
        jobs.refreshFundamentals();
    }

    @Scheduled(cron = "${stockpilot.marketdata.scheduling.news-cron:0 */30 9-17 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "marketdata-news")
    void refreshNews() {
        jobs.refreshNews();
    }
}
