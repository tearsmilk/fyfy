package me.tearsmilk.kitfy.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SpanTest {

    @Test
    public void read() {
        assertEquals(57600, Span.seconds(57600));
        assertEquals(1800, Span.seconds("30m"));
        assertEquals(100800, Span.seconds("1d 4h"));
        assertEquals(100800, Span.seconds("1d4h"));
        assertEquals(604800, Span.seconds("1w"));
        assertEquals(93600, Span.seconds("1\u0434 2\u0447"));
        assertEquals(0, Span.seconds("0"));
    }

    @Test
    public void whatIsNotATime() {
        for (String bad : new String[] {"", "soon", "5x", "1d and 4h", "-5", "1.5h", "h"}) {
            assertEquals(bad, -1, Span.seconds(bad));
        }
    }

    @Test
    public void writtenAndReadAgain() {
        assertEquals("16h", Span.text(57600));
        assertEquals("0", Span.text(0));
        for (long n : new long[] {1, 59, 61, 50000, 359200, 86399, 604800}) {
            assertEquals(n, Span.seconds(Span.text(n)));
        }
    }
}
