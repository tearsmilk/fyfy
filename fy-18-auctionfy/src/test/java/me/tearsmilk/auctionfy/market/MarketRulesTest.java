package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.core.Lot;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MarketRulesTest {

    private static final UUID ME = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final long NOW = 1_000_000;
    private static final MarketRules.Auto AUTO = MarketRules.Auto.DEFAULT;

    private static Lot lot(UUID seller, int amount, long price, boolean full, boolean bids, byte kind) {
        return new Lot(kind, bids, "s", false, seller, "x", new byte[] {kind}, amount, full, price, bids ? 10 : 0, List.of(), 0, NOW + 60_000, 3600);
    }

    private static Lot lot(int amount, long price) {
        return lot(OTHER, amount, price, false, false, (byte) 1);
    }

    @Test
    public void full() {
        assertTrue(MarketRules.isFull("full"));
        assertTrue(MarketRules.isFull("FULL"));
        assertTrue(MarketRules.isFull("фулл"));
        assertFalse(MarketRules.isFull("100"));
    }

    @Test
    public void totalIsPieceTimesAmountUnlessFull() {
        assertEquals(594, MarketRules.total(99, false, 6, 1_000_000_000));
        assertEquals(99, MarketRules.total(99, true, 6, 1_000_000_000));
        assertEquals(-1, MarketRules.total(600_000_000, false, 2, 1_000_000_000));
        assertEquals(-1, MarketRules.total(Long.MAX_VALUE / 2, false, 64, Long.MAX_VALUE));
        assertEquals(-1, MarketRules.total(0, false, 3, 100));
    }

    @Test
    public void unitIsRoundedUp() {
        assertEquals(99, MarketRules.unit(lot(6, 594)));
        assertEquals(34, MarketRules.unit(lot(3, 100)));
    }

    @Test
    public void autoTakesTheCheapestPieceLessAThousand() {
        List<Lot> lots = List.of(lot(6, 600_000), lot(1, 50_000), lot(2, 200_000));
        assertEquals(49_000, MarketRules.auto(lots, l -> true, ME, NOW, AUTO));
    }

    @Test
    public void autoLessAHundredBelowAThousand() {
        assertEquals(899, MarketRules.auto(List.of(lot(1, 999)), l -> true, ME, NOW, AUTO));
        assertEquals(499, MarketRules.auto(List.of(lot(3, 1797)), l -> true, ME, NOW, AUTO)); // 599 a piece
    }

    @Test
    public void autoBorderIsAThousand() {
        assertEquals(1, MarketRules.auto(List.of(lot(1, 1000)), l -> true, ME, NOW, AUTO)); // 1000 - 1000, kept at the least
        assertEquals(1500, MarketRules.auto(List.of(lot(1, 2500)), l -> true, ME, NOW, AUTO));
    }

    @Test
    public void autoNeverBelowOneNorAboveMost() {
        assertEquals(1, MarketRules.auto(List.of(lot(1, 50)), l -> true, ME, NOW, AUTO));
        assertEquals(50_000_000, MarketRules.auto(List.of(lot(1, 900_000_000)), l -> true, ME, NOW, AUTO));
    }

    @Test
    public void autoSkipsOwnBidsOtherThingsAndOldOnes() {
        Lot own = lot(ME, 1, 10, false, false, (byte) 1);
        Lot bids = lot(OTHER, 1, 10, true, true, (byte) 1);
        Lot other = lot(OTHER, 1, 10, false, false, (byte) 2);
        Lot old = new Lot(9, false, "s", false, OTHER, "x", new byte[] {1}, 1, false, 10, 0, List.of(), 0, NOW, 3600);
        Lot good = lot(5, 50_000);
        assertEquals(9_000, MarketRules.auto(List.of(own, bids, other, old, good), l -> l.item()[0] == 1, ME, NOW, AUTO));
        assertEquals(-1, MarketRules.auto(List.of(own, bids, other, old), l -> l.item()[0] == 1, ME, NOW, AUTO));
    }

    @Test
    public void piecesStayBetweenOneAndAll() {
        assertEquals(1, MarketRules.pieces(1, -10, 20));
        assertEquals(1, MarketRules.pieces(5, -10, 20));
        assertEquals(11, MarketRules.pieces(1, 10, 20));
        assertEquals(20, MarketRules.pieces(15, 10, 20));
        assertEquals(3, MarketRules.pieces(7, 0, 3)); // some were bought meanwhile
        assertEquals(1, MarketRules.pieces(Integer.MAX_VALUE, 10, 0));
    }

    @Test
    public void whoMayBuyPieces() {
        assertTrue(MarketRules.pieces(lot(6, 600)));
        assertFalse(MarketRules.pieces(lot(1, 600)));
        assertFalse(MarketRules.pieces(lot(OTHER, 6, 600, true, false, (byte) 1)));
        assertFalse(MarketRules.pieces(lot(OTHER, 6, 600, true, true, (byte) 1)));
    }

    @Test
    public void refusals() {
        assertEquals("gone", MarketRules.refusal(null, ME, 1, NOW));
        assertEquals("gone", MarketRules.refusal(lot(OTHER, 6, 600, true, true, (byte) 1), ME, 6, NOW));
        assertEquals("gone", MarketRules.refusal(lot(6, 600), ME, 6, NOW + 60_000));
        assertEquals("own", MarketRules.refusal(lot(ME, 6, 600, false, false, (byte) 1), ME, 6, NOW));
        assertEquals("changed", MarketRules.refusal(lot(6, 600), ME, 7, NOW));
        assertEquals("changed", MarketRules.refusal(lot(6, 600), ME, 0, NOW));
        assertEquals("only-whole", MarketRules.refusal(lot(OTHER, 6, 600, true, false, (byte) 1), ME, 3, NOW));
        assertNull(MarketRules.refusal(lot(OTHER, 6, 600, true, false, (byte) 1), ME, 6, NOW));
        assertNull(MarketRules.refusal(lot(6, 600), ME, 2, NOW));
    }

    @Test
    public void parts() {
        assertArrayEquals(new long[] {11, 59, 36}, MarketRules.parts((11 * 3600 + 59 * 60 + 36) * 1000L + 400));
        assertArrayEquals(new long[] {30, 0, 0}, MarketRules.parts(30 * 3600_000L));
        assertArrayEquals(new long[] {0, 0, 0}, MarketRules.parts(-5));
    }

    @Test
    public void titlesOnlyKnowTheLimitOfAllPrices() {
        MarketRules.Auto a = MarketRules.Auto.DEFAULT.upTo(1_000_000_000);
        org.junit.Assert.assertEquals("1000 100 1000 1 1000000000", a.minus() + " " + a.smallMinus() + " " + a.border() + " " + a.min() + " " + a.max());
    }

    @Test
    public void thePriceIsForAllAndAPieceCostsAtLeastOne() {
        assertFalse(MarketRules.tooCheap(40_000, false, 47));
        assertFalse(MarketRules.tooCheap(47, false, 47));
        assertTrue(MarketRules.tooCheap(46, false, 47));
        assertFalse("a whole lot may cost less", MarketRules.tooCheap(10, true, 47));
        assertFalse(MarketRules.tooCheap(1, false, 1));
    }

    /** 47 pieces for 40 000: 851 a piece by the division; bought in batches the seller gets exactly 40 000, nobody pays 0. */
    @Test
    public void piecesAddUpToTheTotalExactly() {
        assertEquals(852, Lot.cost(40_000, 47, 1)); // 851.06, rounded up; the last buyers pay less
        java.util.Random r = new java.util.Random(7);
        for (int round = 0; round < 20_000; round++) {
            int amount = 1 + r.nextInt(99);
            long total = amount + (long) r.nextInt(r.nextBoolean() ? 200 : 2_000_000);
            long left = total;
            long paid = 0;
            for (int pieces = amount; pieces > 0; ) {
                int n = 1 + r.nextInt(pieces);
                long cost = Lot.cost(left, pieces, n);
                assertTrue("never free: " + total + "/" + amount, cost >= n);
                assertTrue("never above what is left", cost <= left);
                paid += cost;
                left -= cost;
                pieces -= n;
            }
            assertEquals(total, paid);
        }
    }
}
