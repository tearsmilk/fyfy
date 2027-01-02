package me.tearsmilk.buyerfy.core;

import org.junit.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WeekClockTest {

    private static long at(String text) {
        return ZonedDateTime.parse(text).toInstant().toEpochMilli();
    }

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test
    public void changesExactlyAtTheMoment() {
        WeekClock c = new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, ZoneId.of("Europe/Moscow"));
        long change = at("2026-12-28T00:00:00+03:00");
        assertEquals(LocalDate.parse("2026-12-21"), c.week(change - 1));
        assertEquals(LocalDate.parse("2026-12-28"), c.week(change));
        assertEquals(change, c.next(change - 1));
        assertEquals(at("2027-01-04T00:00:00+03:00"), c.next(change));
    }

    @Test
    public void onTheDayItselfTheHourDecides() {
        WeekClock c = new WeekClock(DayOfWeek.FRIDAY, LocalTime.of(18, 30), ZoneId.of("UTC"));
        assertEquals(LocalDate.parse("2026-12-18"), c.week(at("2026-12-25T18:29:59Z")));
        assertEquals(LocalDate.parse("2026-12-25"), c.week(at("2026-12-25T18:30:00Z")));
    }

    /** The same moment is another week in another zone. */
    @Test
    public void theZoneCounts() {
        long now = at("2026-12-27T21:30:00Z");
        assertEquals(LocalDate.parse("2026-12-28"), new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, ZoneId.of("Europe/Moscow")).week(now));
        assertEquals(LocalDate.parse("2026-12-21"), new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, ZoneId.of("UTC")).week(now));
    }

    /** 2026-03-29 has no 02:30 in Berlin, 2026-10-25 has it twice. */
    @Test
    public void clocksPutForwardAndBack() {
        WeekClock c = new WeekClock(DayOfWeek.SUNDAY, LocalTime.of(2, 30), BERLIN);
        long spring = at("2026-03-29T03:30:00+02:00");
        assertEquals(spring, c.next(at("2026-03-28T12:00:00+01:00")));
        assertEquals(LocalDate.parse("2026-03-22"), c.week(spring - 1));
        assertEquals(LocalDate.parse("2026-03-29"), c.week(spring));
        long autumn = at("2026-10-25T02:30:00+02:00");
        assertEquals(autumn, c.next(at("2026-10-24T12:00:00+02:00")));
        assertEquals("the second 02:30 changes nothing", LocalDate.parse("2026-10-25"), c.week(autumn + 3600_000L));
        assertEquals(at("2026-11-01T02:30:00+01:00"), c.next(autumn));
        assertEquals("a week with an hour less", 167 * 3600_000L, new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, BERLIN).next(at("2026-03-23T00:00:00+01:00"))
                - at("2026-03-23T00:00:00+01:00"));
    }

    @Test
    public void everyMomentOfTwoYearsBelongsToOneWeek() {
        WeekClock c = new WeekClock(DayOfWeek.SUNDAY, LocalTime.of(2, 30), BERLIN);
        long now = at("2026-01-01T00:00:00Z");
        LocalDate before = c.week(now);
        for (int i = 0; i < 2 * 366 * 48; i++, now += 1800_000L) {
            LocalDate week = c.week(now);
            assertTrue(week.equals(before) || week.equals(before.plusWeeks(1)));
            assertTrue(c.next(now) > now && c.next(now) <= now + 169 * 3600_000L);
            assertEquals(week, c.week(c.next(now) - 1));
            assertEquals(week.plusWeeks(1), c.week(c.next(now)));
            before = week;
        }
        assertEquals(WeekClock.number(before) + 1, WeekClock.number(before.plusWeeks(1)));
    }
}
