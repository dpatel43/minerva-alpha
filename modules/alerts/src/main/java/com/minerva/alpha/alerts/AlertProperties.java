package com.minerva.alpha.alerts;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code minerva-alpha.alerts.*}.
 *
 * @param marketOpen     start of the regular session; live price checks run only inside it, on trading days
 *                       ({@link com.minerva.alpha.common.market.UsMarketCalendar}: weekends, exchange holidays
 *                       and 13:00 early closes)
 * @param marketClose    end of a regular session (early-close days end at 13:00)
 * @param extraClosures  unscheduled market closures the calendar can't know (e.g. a national day of mourning)
 * @param liveMaxSymbols most symbols whose live price is checked per run. Each needs one quote call, shared with the
 *                       provider's per-minute limit, so keep it below what fits in the run interval. Symbols beyond it
 *                       wait for the daily close.
 */
@ConfigurationProperties("minerva-alpha.alerts")
public record AlertProperties(
        @DefaultValue("America/New_York") ZoneId marketZone,
        @DefaultValue("09:30") LocalTime marketOpen,
        @DefaultValue("16:00") LocalTime marketClose,
        @DefaultValue("200") int liveMaxSymbols,
        @DefaultValue List<LocalDate> extraClosures,
        @DefaultValue Scheduling scheduling,
        @DefaultValue Push push) {

    /** "-" as a cron disables that job. */
    public record Scheduling(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("0 */5 9-16 * * MON-FRI") String liveCron,
            @DefaultValue("0 30 19 * * MON-FRI") String scoresCron,
            @DefaultValue("*/20 * * * * *") String pushCron) {
    }

    /**
     * @param accessToken only needed if "enhanced push security" is on in the Expo project
     * @param maxAge      events still unsent after this are not pushed any more (they stay in the inbox)
     */
    public record Push(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("https://exp.host") URI baseUrl,
            String accessToken,
            @DefaultValue("100") int batchSize,
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("1h") Duration maxAge) {
    }
}
