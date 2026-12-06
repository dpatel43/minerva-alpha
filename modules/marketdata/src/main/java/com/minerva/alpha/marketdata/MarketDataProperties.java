package com.minerva.alpha.marketdata;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code minerva-alpha.marketdata.*}. Provider keys come from {@code MASSIVE_API_KEY} and {@code FINNHUB_API_KEY}; a
 * provider without a key is skipped.
 *
 * @param livePricesMaxWait how long a live alert check waits for the Finnhub limit per symbol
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
        @DefaultValue("30s") Duration livePricesMaxWait,
        @DefaultValue List<String> starterSymbols,
        @DefaultValue Scheduling scheduling) {

    /**
     * One provider's connection and call limits. The limits are shared by every app instance (Redis token buckets).
     *
     * @param callsPerMinute            all calls, smoothed; stay under the plan's limit (Massive Basic: 5, Finnhub
     *                                  free: 60)
     * @param burst                     most calls allowed at once after a quiet spell (Finnhub also caps 30/second)
     * @param backgroundCallsPerMinute  background jobs' share of {@code callsPerMinute}; the rest is kept for
     *                                  requests a user is waiting for. Unset: jobs may use the whole limit
     * @param interactiveMaxWait        how long a user's request waits for the limit before failing
     * @param backgroundMaxWait         how long a background job's call waits for the limit before failing
     */
    public record Provider(
            String baseUrl,
            String apiKey,
            @DefaultValue("5") int callsPerMinute,
            @DefaultValue("5") int burst,
            Integer backgroundCallsPerMinute,
            @DefaultValue("3s") Duration interactiveMaxWait,
            @DefaultValue("10m") Duration backgroundMaxWait) {

        public Provider {
            if (callsPerMinute < 1 || burst < 1) {
                throw new IllegalArgumentException("calls-per-minute and burst must be at least 1");
            }
            if (backgroundCallsPerMinute != null
                    && (backgroundCallsPerMinute < 1 || backgroundCallsPerMinute > callsPerMinute)) {
                throw new IllegalArgumentException(
                        "background-calls-per-minute must be between 1 and calls-per-minute (" + callsPerMinute + ")");
            }
        }

        public boolean configured() {
            return apiKey != null && !apiKey.isBlank();
        }

        /** Background jobs' calls per minute: their share, or the whole limit if none is set. */
        public int backgroundLimit() {
            return backgroundCallsPerMinute == null ? callsPerMinute : backgroundCallsPerMinute;
        }

        /** Whether background jobs have a separate, smaller share. */
        public boolean reservesForInteractive() {
            return backgroundLimit() < callsPerMinute;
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
