package com.minerva.alpha.common.market;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;

/**
 * US stock market (NYSE/Nasdaq) trading days and closing times, computed from the exchanges' fixed holiday rules, so
 * no calendar service is needed. Dates are in US Eastern time.
 *
 * <p>Full-day holidays: New Year's Day, Martin Luther King Jr. Day, Washington's Birthday, Good Friday, Memorial Day,
 * Juneteenth (from 2022), Independence Day, Labor Day, Thanksgiving and Christmas. A holiday on a Saturday is
 * observed the Friday before and one on a Sunday the Monday after, except New Year's Day on a Saturday, which isn't
 * observed (the exchanges don't close on the last trading day of the year).
 *
 * <p>Early closes (13:00): the day before Independence Day, the day after Thanksgiving and Christmas Eve, when they
 * are trading days.
 *
 * <p>Unscheduled closures (national days of mourning, storms) can't be computed; callers take those from
 * configuration.
 */
public final class UsMarketCalendar {

    public static final LocalTime OPEN = LocalTime.of(9, 30);
    public static final LocalTime CLOSE = LocalTime.of(16, 0);
    public static final LocalTime EARLY_CLOSE = LocalTime.of(13, 0);

    private UsMarketCalendar() {
    }

    /** Whether the market trades on {@code date}: a weekday that isn't a holiday. */
    public static boolean isTradingDay(LocalDate date) {
        return !isWeekend(date) && !isHoliday(date);
    }

    /** The closing time on {@code date}: 16:00, 13:00 on early-close days, empty when the market is closed. */
    public static Optional<LocalTime> close(LocalDate date) {
        if (!isTradingDay(date)) {
            return Optional.empty();
        }
        return Optional.of(isEarlyClose(date) ? EARLY_CLOSE : CLOSE);
    }

    /** Whether {@code date} is a full-day exchange holiday (as observed). Weekends are not holidays. */
    public static boolean isHoliday(LocalDate date) {
        if (isWeekend(date)) {
            return false;
        }
        int year = date.getYear();
        return date.equals(newYearsObserved(year))
                || date.equals(nth(year, Month.JANUARY, DayOfWeek.MONDAY, 3))
                || date.equals(nth(year, Month.FEBRUARY, DayOfWeek.MONDAY, 3))
                || date.equals(easterSunday(year).minusDays(2))
                || date.equals(LocalDate.of(year, Month.MAY, 31).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
                || (year >= 2022 && date.equals(observed(LocalDate.of(year, Month.JUNE, 19))))
                || date.equals(observed(LocalDate.of(year, Month.JULY, 4)))
                || date.equals(nth(year, Month.SEPTEMBER, DayOfWeek.MONDAY, 1))
                || date.equals(thanksgiving(year))
                || date.equals(observed(LocalDate.of(year, Month.DECEMBER, 25)));
    }

    /** Whether the market closes at 13:00 on {@code date} (only meaningful on trading days). */
    public static boolean isEarlyClose(LocalDate date) {
        int year = date.getYear();
        boolean candidate = date.equals(LocalDate.of(year, Month.JULY, 3))
                || date.equals(thanksgiving(year).plusDays(1))
                || date.equals(LocalDate.of(year, Month.DECEMBER, 24));
        return candidate && !isWeekend(date) && !isHoliday(date);
    }

    /** Easter Sunday (Gregorian calendar; the anonymous algorithm, also known as Meeus/Jones/Butcher). */
    static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }

    /** January 1st, or the Monday after when it's a Sunday; not observed when it's a Saturday. */
    private static LocalDate newYearsObserved(int year) {
        LocalDate day = LocalDate.of(year, Month.JANUARY, 1);
        return day.getDayOfWeek() == DayOfWeek.SUNDAY ? day.plusDays(1) : day;
    }

    private static LocalDate observed(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY -> day.minusDays(1);
            case SUNDAY -> day.plusDays(1);
            default -> day;
        };
    }

    private static LocalDate thanksgiving(int year) {
        return nth(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4);
    }

    private static LocalDate nth(int year, Month month, DayOfWeek day, int n) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, day));
    }

    private static boolean isWeekend(LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
    }
}
