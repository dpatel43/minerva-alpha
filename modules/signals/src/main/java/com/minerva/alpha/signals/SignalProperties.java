package com.minerva.alpha.signals;

import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code minerva-alpha.signals.*}. */
@ConfigurationProperties("minerva-alpha.signals")
public record SignalProperties(
        @DefaultValue("SPY") String benchmark,
        @DefaultValue("7") int newsDays,
        @DefaultValue("5") double changeThreshold,
        @DefaultValue("America/New_York") ZoneId marketZone,
        @DefaultValue Scheduling scheduling) {

    /** "-" as the cron disables the job. */
    public record Scheduling(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("0 0 19 * * MON-FRI") String recalculateCron) {
    }
}
