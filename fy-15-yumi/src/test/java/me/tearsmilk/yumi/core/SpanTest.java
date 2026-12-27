package me.tearsmilk.yumi.core;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SpanTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private static String end(String from, String time) {
        long at = ZonedDateTime.parse(from + ":00+01:00[Europe/Berlin]").toInstant().toEpochMilli();
        return java.time.Instant.ofEpochMilli(Span.parse(time).end(at, ZONE)).atZone(ZONE).toLocalDateTime().toString();
    }

    @Test
    public void mIsAMonth() {
        assertEquals("2027-03-10T12:00", end("2027-01-10T12:00", "2m"));
        assertEquals("the last day", "2027-02-28T12:00", end("2027-01-31T12:00", "1m"));
        assertEquals("2030-01-10T12:00", end("2027-01-10T12:00", "3y"));
        assertEquals("2027-01-11T12:00", end("2027-01-10T12:00", "1d"));
        assertEquals("2027-02-25T12:00", end("2027-01-10T12:00", "1m15d"));
        assertEquals("2027-02-25T12:00", end("2027-01-10T12:00", "1M 15D"));
        assertEquals("2027-01-24T14:00", end("2027-01-10T12:00", "2w2h"));
        assertEquals("2027-01-10T12:10:05", end("2027-01-10T12:00", "10min5s"));
    }

    @Test
    public void whatIsNone() {
        for (String s : new String[] {"", "d", "1", "1x", "-1d", "1d2", "x1d", "1.5d", "9999999d", "101y", "0d", "1d-", "٣d"}) {
            assertNull(s, Span.parse(s));
        }
        assertTrue(Span.parse("forever").forever());
        assertEquals(0, Span.FOREVER.end(5, ZONE));
    }
}
