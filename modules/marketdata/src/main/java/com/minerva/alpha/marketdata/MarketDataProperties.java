package com.minerva.alpha.marketdata;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code minerva-alpha.marketdata.*}. Provider keys come from {@code MASSIVE_API_KEY} and {@code FINNHUB_API_KEY}; a
 * provider without a key is skipped.
 */
@ConfigurationProperties("minerva-alpha.marketdata")
public record MarketDataProperties(
        @DefaultValue Provider massive,
        @DefaultValue Provider finnhub,
        @DefaultValue Retry retry,
        @DefaultValue("America/New_York") ZoneId marketZone,
        @DefaultValue("2") int historyYears,
        @DefaultValue("3") int backfillBatchSize,
        @DefaultValue("5") int maxCatchUpDays,
        @DefaultValue("2") int newsLookbackDays,
        @DefaultValue("60s") Duration quoteCacheTtl,
        @DefaultValue List<String> starterSymbols,
        @DefaultValue Scheduling scheduling) {

    /**
     * @param callsPerMinute stay under the plan's limit (Massive Basic: 5, Finnhub free: 60)
     */
    public record Provider(String baseUrl, String apiKey, @DefaultValue("5") int callsPerMinute) {

        public boolean configured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }

    /** Retries for HTTP 429, 5xx and connection errors; the wait grows linearly with each attempt. */
    public record Retry(@DefaultValue("3") int maxAttempts, @DefaultValue("15s") Duration backoff) {
    }

    /** Cron expressions are in {@link #marketZone()}; "-" disables a job. */
    public record Scheduling(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("0 0 6 * * *") String symbolsCron,
            @DefaultValue("0 30 18 * * MON-FRI") String dailyBarsCron,
            @DefaultValue("0 */5 * * * *") String backfillCron,
            @DefaultValue("0 0 7 * * *") String fundamentalsCron,
            @DefaultValue("0 */30 9-17 * * MON-FRI") String newsCron) {
    }
}
