package me.tearsmilk.auctionfy.util;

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
        assertEquals(12, Numbers.whole("12"));
        assertEquals(1000, Numbers.whole("1k"));
        for (String no : new String[] {"", "-5", "5-", "abc", "1.5.5", "5kkk", "9999999999999", "1e9", "999999999999m", "k", "٣"}) {
            assertEquals(no, -1, Numbers.cents(no));
        }
        assertEquals("no half coins", -1, Numbers.whole("1.5"));
        assertEquals(9_999_999, Numbers.whole("9999999"));
        assertEquals(5_000_000_000L, Numbers.whole("5000m"));
        assertEquals(-1, Numbers.whole("0"));
        assertEquals(-1, Numbers.whole("-1000"));
    }
}
