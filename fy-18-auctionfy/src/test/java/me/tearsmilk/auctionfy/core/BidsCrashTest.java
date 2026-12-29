package me.tearsmilk.auctionfy.core;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Bids of the bids part, through the real Desk: refunds, skipped cells, the end, and a server that dies at every step. */
public class BidsCrashTest {

    private static final UUID A = new UUID(2, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(2, 3);
    private static final UUID D = new UUID(2, 4);
    private static final UUID[] ALL = {A, B, C, D};
    private static final long HOUR = 3600;
    private static final double START = 1_000_000;

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private Map<UUID, Double> coins;
    private long[] clock;

    private World world(File folder, int seed) throws Exception {
        coins = new HashMap<>();
        clock = new long[] {1_700_000_000_000L};
        World w = new World(folder, "one", new Random(seed), coins, clock);
        for (UUID u : ALL) {
            coins.put(u, START);
            w.join(u, "P" + u.getLeastSignificantBits());
        }
        w.rest();
        w.put(A, 7, 2);
        w.save(A);
        w.sell(A, 7, 2, new Desk.Draft(true, true, 1000, 100, HOUR, 24 * HOUR, 4));
        w.rest();
        w.save(A);
        w.said.clear();
        return w;
    }

    private Lot lot(World w) {
        assertEquals(1, w.desk.lots().size());
        return w.desk.lots().iterator().next();
    }

    /** No coin comes or goes: what players have, what they are owed and the highest bid. */
    private void balanced(World w, String at) throws Exception {
        assertEquals(at, 4 * START, coins.values().stream().mapToDouble(d -> d).sum() + World.owed(w.db), 0);
    }

    private void rejoin(World w) {
        for (UUID u : ALL) {
            if (!w.sessions.containsKey(u)) {
                w.join(u, "P" + u.getLeastSignificantBits());
            }
        }
        for (int i = 0; i < 3; i++) {
            w.rest();
        }
    }

    @Test
    public void everyOneOutbidGetsHisCoinsBack() throws Exception {
        World w = world(dir.newFolder(), 1);
        long id = lot(w).id();
        w.desk.bid(B, id, 0, 0);
        w.rest();
        assertEquals(START - 1000, coins.get(B), 0);
        w.desk.bid(C, id, 2, 1); // skips cell 1
        w.rest();
        assertEquals("B has his coins again", START, coins.get(B), 0);
        assertEquals(START - 1200, coins.get(C), 0);
        Lot l = lot(w);
        assertEquals("P3", l.at(1).name());
        assertEquals("P3", l.at(2).name());
        assertEquals(3, l.free());
        w.desk.bid(D, id, 10, 3);
        w.rest();
        assertEquals("C has his coins again", START, coins.get(C), 0);
        assertEquals(START - 2000, coins.get(D), 0);
        w.desk.bid(D, id, 12, 11);
        w.rest();
        assertEquals("raising his own bid costs only the difference", START - 2200, coins.get(D), 0);
        assertTrue(w.said.toString(), w.said.contains("OUTBID 2 1000 P3") && w.said.contains("OUTBID 2 1200 P4"));
        balanced(w, "after the bids");
        clock[0] += HOUR * 1000;
        w.rest();
        assertEquals("the winner has the item", 2, w.has(D, 7));
        assertEquals("the seller has the highest bid", START + 2200, coins.get(A), 0);
        assertEquals(START, coins.get(B), 0);
        assertEquals(START, coins.get(C), 0);
        assertTrue(w.desk.lots().isEmpty());
        balanced(w, "at the end");
        assertEquals("", w.log.toString());
    }

    @Test
    public void whatCannotBeBid() throws Exception {
        World w = world(dir.newFolder(), 2);
        long id = lot(w).id();
        w.desk.bid(A, id, 0, 0);
        assertEquals("[own]", w.said.toString());
        w.said.clear();
        w.desk.bid(B, id, 5, 0);
        w.rest();
        w.said.clear();
        w.desk.bid(C, id, 3, 0);
        assertEquals("an old view", "[changed]", w.said.toString());
        w.said.clear();
        w.desk.bid(C, id, 5, 6);
        assertEquals("a cell that is taken", "[changed]", w.said.toString());
        w.said.clear();
        coins.put(C, 10D);
        w.desk.bid(C, id, 6, 6);
        assertEquals("[not-enough]", w.said.toString());
        coins.put(C, START);
        balanced(w, "nothing was taken");
    }

    @Test
    public void nobodyBidsAndItGoesBack() throws Exception {
        World w = world(dir.newFolder(), 3);
        clock[0] += HOUR * 1000;
        w.rest();
        assertTrue(w.desk.lots().isEmpty());
        assertEquals(1, w.desk.box(A).size());
        assertEquals(Store.Kind.EXPIRED, w.desk.box(A).get(0).kind());
        assertEquals(START, coins.get(A), 0);
    }

    /** The server dies after any step of a bid that outbids another one, and after any step of the end. */
    @Test
    public void aCrashAtEveryStep() throws Exception {
        int steps = 0;
        int ends = 0;
        for (int k = 0; k < 200; k++) {
            World w = world(dir.newFolder("bid" + k), 10 + k);
            long id = lot(w).id();
            w.desk.bid(B, id, 0, 0);
            w.rest();
            w.desk.bid(C, id, 3, 1);
            int done = 0;
            while (done < k && w.step()) {
                done++;
            }
            boolean last = done < k;
            w.crash();
            rejoin(w);
            String at = "crash after " + done + " steps of the bid";
            balanced(w, at);
            Lot l = lot(w);
            if (l.free() == 4) {
                assertEquals(at, START - 1300, coins.get(C), 0);
                assertEquals(at, START, coins.get(B), 0);
            } else {
                assertEquals(at, 1, l.free());
                assertEquals(at, START, coins.get(C), 0);
                assertEquals(at, START - 1000, coins.get(B), 0);
            }
            long top = l.now();
            UUID winner = l.top().who();

            clock[0] += HOUR * 1000;
            w.desk.tick();
            int end = 0;
            while (end < k && w.step()) {
                end++;
            }
            w.crash();
            rejoin(w);
            at += ", " + end + " steps of the end";
            assertTrue(at, w.desk.lots().isEmpty());
            assertEquals(at, 2, w.has(winner, 7));
            assertEquals(at, START + top, coins.get(A), 0);
            assertEquals(at, 4 * START, coins.values().stream().mapToDouble(d -> d).sum(), 0);
            assertEquals(at, 0, World.owed(w.db));
            assertTrue(at + w.purse.left(), w.purse.left().isEmpty());
            assertTrue(at, !w.log.toString().contains("should not have"));
            w.db.close();
            steps = Math.max(steps, done);
            ends = Math.max(ends, end);
            if (last && end < k) {
                break;
            }
        }
        assertTrue("the bid has several steps: " + steps, steps >= 3);
        assertTrue("the end has several steps: " + ends, ends >= 3);
    }
}
