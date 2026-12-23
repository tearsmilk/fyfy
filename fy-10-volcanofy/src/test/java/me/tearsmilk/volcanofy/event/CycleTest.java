package me.tearsmilk.volcanofy.event;

import org.junit.Test;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class CycleTest {

    @Test
    public void timesAreReadHoweverYamlSeesThem() {
        assertEquals(LocalTime.of(18, 30), Cycle.time("18:30"));
        assertEquals(LocalTime.of(18, 30), Cycle.time(18 * 60 + 30));
        assertEquals(LocalTime.of(9, 5), Cycle.time(" 9:05 "));
        assertNull(Cycle.time("25:00"));
        assertNull(Cycle.time("noon"));
        assertNull(Cycle.time(5000));
    }

    @Test
    public void theNextTimeIsFound() {
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 31, 20, 0, 0, 0, ZoneId.of("Europe/Moscow"));
        LocalTime a = LocalTime.of(18, 0);
        LocalTime b = LocalTime.of(21, 30);
        assertEquals(now.withHour(21).withMinute(30), Cycle.after(now, Arrays.asList(a, b)));
        assertEquals(now.plusDays(1).withHour(18), Cycle.after(now, Arrays.asList(a)));
        assertEquals(now.plusDays(1), Cycle.after(now, Arrays.asList(LocalTime.of(20, 0))));
        assertNull(Cycle.after(now, Arrays.asList()));
    }
}
