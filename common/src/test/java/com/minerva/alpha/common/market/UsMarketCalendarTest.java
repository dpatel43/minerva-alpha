package com.minerva.alpha.common.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Checked against the exchanges' published holiday calendars. */
class UsMarketCalendarTest {

    static Stream<Arguments> holidaysByYear() {
        return Stream.of(
                Arguments.of(2024, List.of("2024-01-01", "2024-01-15", "2024-02-19", "2024-03-29", "2024-05-27",
                        "2024-06-19", "2024-07-04", "2024-09-02", "2024-11-28", "2024-12-25")),
                // 2025-01-09 (national day of mourning) was unscheduled, so it's configuration, not the calendar
                Arguments.of(2025, List.of("2025-01-01", "2025-01-20", "2025-02-17", "2025-04-18", "2025-05-26",
                        "2025-06-19", "2025-07-04", "2025-09-01", "2025-11-27", "2025-12-25")),
                // Independence Day on a Saturday: observed Friday July 3
                Arguments.of(2026, List.of("2026-01-01", "2026-01-19", "2026-02-16", "2026-04-03", "2026-05-25",
                        "2026-06-19", "2026-07-03", "2026-09-07", "2026-11-26", "2026-12-25")),
                // Juneteenth and Christmas on Saturdays (observed Fridays), Independence Day on a Sunday (Monday)
                Arguments.of(2027, List.of("2027-01-01", "2027-01-18", "2027-02-15", "2027-03-26", "2027-05-31",
                        "2027-06-18", "2027-07-05", "2027-09-06", "2027-11-25", "2027-12-24")));
    }

    @ParameterizedTest
    @MethodSource("holidaysByYear")
    void findsEveryHolidayAndNothingElse(int year, List<String> expected) {
        List<String> found = LocalDate.of(year, 1, 1).datesUntil(LocalDate.of(year + 1, 1, 1))
                .filter(UsMarketCalendar::isHoliday)
                .map(LocalDate::toString)
                .toList();
        assertThat(found).containsExactlyElementsOf(expected);
    }

    @Test
    void newYearsDayOnASaturdayIsNotObserved() {
        // 2022-01-01 was a Saturday: Friday 2021-12-31 was a trading day
        assertThat(UsMarketCalendar.isTradingDay(LocalDate.of(2021, 12, 31))).isTrue();
        // 2023-01-01 was a Sunday: observed Monday 2023-01-02
        assertThat(UsMarketCalendar.isHoliday(LocalDate.of(2023, 1, 2))).isTrue();
    }

    @Test
    void juneteenthStartsIn2022() {
        assertThat(UsMarketCalendar.isTradingDay(LocalDate.of(2021, 6, 18))).isTrue();
        // 2022-06-19 was a Sunday: observed Monday 2022-06-20
        assertThat(UsMarketCalendar.isHoliday(LocalDate.of(2022, 6, 20))).isTrue();
    }

    @Test
    void earlyClosesAreAt1pm() {
        assertThat(UsMarketCalendar.close(LocalDate.of(2024, 7, 3))).contains(LocalTime.of(13, 0));
        assertThat(UsMarketCalendar.close(LocalDate.of(2024, 11, 29))).contains(LocalTime.of(13, 0));
        assertThat(UsMarketCalendar.close(LocalDate.of(2024, 12, 24))).contains(LocalTime.of(13, 0));
        assertThat(UsMarketCalendar.close(LocalDate.of(2026, 11, 27))).contains(LocalTime.of(13, 0));
        assertThat(UsMarketCalendar.close(LocalDate.of(2026, 12, 24))).contains(LocalTime.of(13, 0));
    }

    @Test
    void anEarlyCloseDayThatIsAHolidayOrWeekendStaysClosed() {
        // July 3 2026 is the observed Independence Day; Dec 24 2027 the observed Christmas
        assertThat(UsMarketCalendar.close(LocalDate.of(2026, 7, 3))).isEmpty();
        assertThat(UsMarketCalendar.close(LocalDate.of(2027, 12, 24))).isEmpty();
        // Dec 24 2022 was a Saturday
        assertThat(UsMarketCalendar.close(LocalDate.of(2022, 12, 24))).isEmpty();
    }

    @Test
    void ordinaryDays() {
        assertThat(UsMarketCalendar.close(LocalDate.of(2026, 12, 7))).contains(LocalTime.of(16, 0));
        assertThat(UsMarketCalendar.close(LocalDate.of(2026, 12, 6))).isEmpty(); // Sunday
        assertThat(UsMarketCalendar.isHoliday(LocalDate.of(2026, 12, 6))).isFalse();
    }

    @Test
    void easter() {
        assertThat(UsMarketCalendar.easterSunday(2024)).isEqualTo(LocalDate.of(2024, 3, 31));
        assertThat(UsMarketCalendar.easterSunday(2025)).isEqualTo(LocalDate.of(2025, 4, 20));
        assertThat(UsMarketCalendar.easterSunday(2026)).isEqualTo(LocalDate.of(2026, 4, 5));
        assertThat(UsMarketCalendar.easterSunday(2038)).isEqualTo(LocalDate.of(2038, 4, 25));
    }
}
