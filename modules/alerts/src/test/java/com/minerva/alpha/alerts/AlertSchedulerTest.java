package com.minerva.alpha.alerts;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

class AlertSchedulerTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static boolean openAt(String newYorkTime, List<LocalDate> extraClosures) {
        AlertProperties properties = new AlertProperties(NEW_YORK, LocalTime.of(9, 30), LocalTime.of(16, 0), 200,
                extraClosures,
                new AlertProperties.Scheduling(true, "-", "-", "-"),
                new AlertProperties.Push(true, URI.create("http://localhost"), null, 100, 3, Duration.ofHours(1)));
        Clock clock = Clock.fixed(LocalDateTime.parse(newYorkTime).atZone(NEW_YORK).toInstant(), NEW_YORK);
        return new AlertScheduler(null, null, properties, null, clock).marketOpen();
    }

    private static boolean openAt(String newYorkTime) {
        return openAt(newYorkTime, List.of());
    }

    @Test
    void openDuringTheSessionOnATradingDay() {
        assertThat(openAt("2026-12-07T09:29")).isFalse();
        assertThat(openAt("2026-12-07T09:30")).isTrue();
        assertThat(openAt("2026-12-07T15:55")).isTrue();
        assertThat(openAt("2026-12-07T16:00")).isTrue();
        assertThat(openAt("2026-12-07T16:05")).isFalse();
    }

    @Test
    void closedOnWeekendsAndHolidays() {
        assertThat(openAt("2026-12-06T11:00")).as("Sunday").isFalse();
        assertThat(openAt("2026-11-26T11:00")).as("Thanksgiving").isFalse();
        assertThat(openAt("2026-12-25T11:00")).as("Christmas").isFalse();
        assertThat(openAt("2026-04-03T11:00")).as("Good Friday").isFalse();
    }

    @Test
    void earlyCloseDaysStopAt1pm() {
        assertThat(openAt("2026-11-27T12:55")).isTrue();
        assertThat(openAt("2026-11-27T13:05")).isFalse();
        assertThat(openAt("2026-12-24T14:00")).isFalse();
    }

    @Test
    void configuredClosuresCount() {
        assertThat(openAt("2026-12-08T11:00", List.of(LocalDate.of(2026, 12, 8)))).isFalse();
        assertThat(openAt("2026-12-09T11:00", List.of(LocalDate.of(2026, 12, 8)))).isTrue();
    }
}
