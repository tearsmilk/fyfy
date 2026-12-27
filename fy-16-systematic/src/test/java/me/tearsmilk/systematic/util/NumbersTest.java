package me.tearsmilk.systematic.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class NumbersTest {

    @Test
    public void asPlayersWriteThem() {
        assertEquals(6_000_000, Numbers.cents("60000"));
        assertEquals(6_000_000, Numbers.cents("60 000"));
        assertEquals(6_000_000, Numbers.cents("60k"));
        assertEquals("Russian", 6_000_000, Numbers.cents("60К"));
        assertEquals(6_000_000, Numbers.cents("60000.00"));
        assertEquals(150_000_000, Numbers.cents("1,5м"));
        assertEquals(150_000_000, Numbers.cents("1.5kk"));
        assertEquals(1234, Numbers.cents("12.34"));
        assertEquals(12, Numbers.count("12"));
        assertEquals(1000, Numbers.count("1k"));
        for (String no : new String[] {"", "-5", "5-", "abc", "1.5.5", "5kkk", "9999999999999", "1e9", "999999999999m", "k", "٣"}) {
            assertEquals(no, -1, Numbers.cents(no));
        }
        assertEquals("no half pebbles", -1, Numbers.count("1.5"));
        assertEquals(-1, Numbers.count("9999999"));
    }
}
