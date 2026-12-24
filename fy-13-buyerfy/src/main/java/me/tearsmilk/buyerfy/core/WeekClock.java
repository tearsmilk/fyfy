package me.tearsmilk.buyerfy.core;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/** When the seasonal goods change: once a week at a fixed moment. A pure function of time, so a restart cannot move it. */
public final class WeekClock {

    public final DayOfWeek day;
    public final LocalTime time;
    public final ZoneId zone;

    public WeekClock(DayOfWeek day, LocalTime time, ZoneId zone) {
        this.day = day;
        this.time = time;
        this.zone = zone;
    }

    /** A time that does not exist on the day clocks are put forward is the one right after the gap. */
    private long at(LocalDate date) {
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli();
    }

    /** The day on which the week of this moment has begun. It names the week. */
    public LocalDate week(long now) {
        LocalDate date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(day));
        return at(date) > now ? date.minusWeeks(1) : date;
    }

    /** The moment of the next change, always after now. */
    public long next(long now) {
        return at(week(now).plusWeeks(1));
    }

    /** Counts the weeks since 1970; two neighbours differ by one. */
    public static long number(LocalDate week) {
        return Math.floorDiv(week.toEpochDay(), 7L);
    }
}
