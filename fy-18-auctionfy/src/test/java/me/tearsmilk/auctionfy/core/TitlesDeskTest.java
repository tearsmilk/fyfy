package me.tearsmilk.auctionfy.core;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Title tags as Selling puts them up: one piece, whole only, a day on sale, 1..1 000 000 000, for ever in the box. */
public class TitlesDeskTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(1, 2);
    private static final long HOUR = 3600;
    private static final long DAY = 24 * HOUR;
    private static final int TAG = 9;

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final Map<UUID, Double> coins = new HashMap<>();
    private final long[] clock = {1_700_000_000_000L};
    private World w;

    /** What Selling.market makes of a title, whatever price form and time he asked for. */
    private static Desk.Draft market(long price) {
        return new Desk.Draft(false, true, price, 0, DAY, 0, 4);
    }

    /** What Selling.bids makes of a title. */
    private static Desk.Draft bids(long start, long step) {
        return new Desk.Draft(true, true, start, step, DAY, 0, 4);
    }

    @Before
    public void setUp() throws Exception {
        w = new World(dir.getRoot(), "one", new Random(1), coins, clock);
        coins.put(A, 1_000_000D);
        coins.put(B, 3e9);
        w.join(A, "P1");
        w.join(B, "P2");
        w.rest();
        w.said.clear();
    }

    private Lot only() {
        assertEquals(1, w.desk.lots().size());
        return w.desk.lots().iterator().next();
    }

    private String said() {
        String s = w.said.toString();
        w.said.clear();
        return s;
    }

    @Test
    public void oneTagWholeForADay() {
        w.put(A, TAG, 1);
        w.sell(A, TAG, 1, market(1_000_000_000));
        w.run();
        Lot l = only();
        assertEquals(1, l.amount());
        assertTrue("no piece buying", l.full());
        assertEquals(0, l.keep());
        assertEquals("a day on sale", DAY * 1000, l.ends() - l.created());
        clock[0] += (DAY - 60) * 1000;
        w.rest();
        assertEquals("still on sale after 12 h and more", 1, w.desk.lots().size());
        said();
        w.desk.buy(B, l.id(), 1, 1_000_000_000);
        w.rest();
        assertEquals(1, w.has(B, TAG));
        assertEquals("the general most price is paid", 2e9, coins.get(B), 0);
        assertEquals(1_001_000_000, coins.get(A), 0);
    }

    @Test
    public void theCheapestPrice() {
        w.put(A, TAG, 1);
        w.sell(A, TAG, 1, market(1));
        w.run();
        said();
        w.desk.buy(B, only().id(), 1, 1);
        w.rest();
        assertEquals(1, w.has(B, TAG));
    }

    @Test
    public void unsoldItWaitsForEver() {
        w.put(A, TAG, 1);
        w.sell(A, TAG, 1, market(500));
        w.run();
        clock[0] += DAY * 1000;
        w.rest();
        assertTrue(w.desk.lots().isEmpty());
        assertEquals(1, w.desk.box(A).size());
        assertEquals(0, w.desk.box(A).get(0).until());
        clock[0] += 100_000 * HOUR * 1000;
        w.rest();
        assertEquals("years later it is still there", 1, w.desk.box(A).size());
        w.desk.take(A, w.desk.box(A).get(0).id(), false);
        w.run();
        assertEquals(1, w.has(A, TAG));
    }

    @Test
    public void bidsWithNobodyWaitForEver() {
        w.put(A, TAG, 1);
        w.sell(A, TAG, 1, bids(1, 1));
        w.run();
        assertEquals(DAY * 1000, only().ends() - only().created());
        clock[0] += DAY * 1000;
        w.rest();
        clock[0] += 100_000 * HOUR * 1000;
        w.rest();
        assertEquals(1, w.desk.box(A).size());
        assertEquals(0, w.desk.box(A).get(0).until());
    }

    @Test
    public void bidsUpToTheGeneralMost() {
        w.put(A, TAG, 1);
        w.sell(A, TAG, 1, bids(900_000_000, 100_000_000));
        w.run();
        said();
        w.desk.bid(B, only().id(), 2, 0);
        assertEquals("over 1 000 000 000", "[too-much]", said());
        w.desk.bid(B, only().id(), 1, 0);
        w.rest();
        assertEquals(1_000_000_000, only().now());
        clock[0] += DAY * 1000;
        w.rest();
        assertEquals(1, w.has(B, TAG));
        assertEquals(1_001_000_000, coins.get(A), 0);
    }

    @Test
    public void takenOffOrRemovedItWaitsForEver() {
        w.put(A, TAG, 2);
        w.sell(A, TAG, 1, market(500));
        w.run();
        w.desk.off(A, only().id());
        w.run();
        w.sell(A, TAG, 1, bids(10, 1));
        w.run();
        w.desk.remove(only().id(), l -> { });
        w.rest();
        clock[0] += 100_000 * HOUR * 1000;
        w.rest();
        assertEquals(2, w.has(A, TAG) + w.desk.box(A).size());
        assertTrue(w.desk.box(A).stream().allMatch(b -> b.until() == 0));
    }
}
