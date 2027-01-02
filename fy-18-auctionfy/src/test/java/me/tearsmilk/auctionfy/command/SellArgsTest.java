package me.tearsmilk.auctionfy.command;

import me.tearsmilk.auctionfy.command.SellArgs.Kind;
import me.tearsmilk.auctionfy.command.SellArgs.Sell;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SellArgsTest {

    private static Sell p(String line) {
        return SellArgs.parse(line.isEmpty() ? new String[0] : line.split(" "));
    }

    @Test
    public void market() {
        assertEquals(new Sell(Kind.MARKET, 1000, 0, 0, -1, null), p("1000"));
        assertEquals(50_000, p("50k").price());
        assertEquals(50_000, p("50К").price());
        assertEquals(2_000_000, p("2m").price());
        assertEquals(1_500_000, p("1.5м").price());
        assertEquals(Kind.FULL, p("594 full").kind());
        assertEquals(594, p("594 FULL").price());
    }

    @Test
    public void auto() {
        assertEquals(Kind.AUTO, p("auto").kind());
        assertEquals(Kind.AUTO, p("Auto").kind());
    }

    @Test
    public void bids() {
        Sell s = p("50m 4.5m");
        assertEquals(Kind.BIDS, s.kind());
        assertEquals(50_000_000, s.price());
        assertEquals(4_500_000, s.step());
        assertEquals(0, s.seconds());
        assertEquals(30 * 60, p("100 10 30m").seconds());
        assertEquals(6 * 3600, p("100 10 6h").seconds());
        assertEquals(6 * 3600, p("100 10 6ч").seconds());
        assertEquals(3 * 3600, p("100 10 3").seconds());
    }

    @Test
    public void wrong() {
        assertEquals("usage", p("").why());
        assertEquals("usage", p("1 2 3 4").why());
        assertEquals(0, p("abc").bad());
        assertEquals("sum", p("0").why());
        assertEquals("sum", p("-5").why());
        assertEquals(1, p("100 nope").bad());
        assertEquals("sum", p("100 0").why());
        assertEquals("time", p("100 10 soon").why());
        assertEquals(2, p("100 10 0h").bad());
        assertEquals(Kind.WRONG, p("auto full").kind());
    }
}
