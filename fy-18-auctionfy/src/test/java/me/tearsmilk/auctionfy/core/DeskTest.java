package me.tearsmilk.auctionfy.core;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DeskTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(1, 2);
    private static final UUID C = new UUID(1, 3);
    private static final long HOUR = 3600;

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final Map<UUID, Double> coins = new HashMap<>();
    private final long[] clock = {1_700_000_000_000L};
    private World w;

    private static Desk.Draft market(long price) {
        return new Desk.Draft(false, false, price, 0, 12 * HOUR, 24 * HOUR, 4);
    }

    private static Desk.Draft bids(long start, long step) {
        return new Desk.Draft(true, true, start, step, HOUR, 24 * HOUR, 4);
    }

    @Before
    public void setUp() throws Exception {
        w = new World(dir.getRoot(), "one", new Random(1), coins, clock);
        for (UUID u : new UUID[] {A, B, C}) {
            coins.put(u, 1_000_000D);
            w.join(u, "P" + u.getLeastSignificantBits());
        }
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
    public void aPriceForAllAndForOne() {
        assertEquals(594, Lot.cost(594, 6, 6));
        assertEquals(99, Lot.cost(594, 6, 1));
        assertEquals("rounded up", 34, Lot.cost(100, 3, 1));
        for (long price : new long[] {1, 7, 100, 999_999_999}) { // one by one it is never cheaper, and the last one takes what is left
            long left = price;
            long paid = 0;
            for (int n = 64; n > 0; n--) {
                long c = Lot.cost(left, n, 1);
                assertTrue(c >= 0 && c <= left);
                left -= c;
                paid += c;
            }
            assertEquals(price, paid);
            assertEquals(0, left);
        }
    }

    @Test
    public void sellingAndBuying() {
        w.put(A, 5, 8);
        w.sell(A, 5, 6, market(594));
        w.run();
        assertEquals(2, w.has(A, 5));
        Lot l = only();
        assertEquals("[put]", said());
        w.desk.buy(A, l.id(), 1, 99);
        assertEquals("[own]", said());
        w.desk.buy(B, l.id(), 2, 200);
        assertEquals("[changed]", said());
        w.desk.buy(B, l.id(), 2, 198);
        w.run();
        assertEquals("[bought, SOLD 2 198 P2]", said());
        assertEquals(2, w.has(B, 5));
        w.rest();
        assertEquals(999_802, coins.get(B), 0);
        assertEquals(1_000_198, coins.get(A), 0);
        assertEquals("4 396", only().amount() + " " + only().price());
        w.desk.buy(C, l.id(), 4, 396);
        w.rest();
        assertEquals(4, w.has(C, 5));
        assertTrue(w.desk.lots().isEmpty());
        w.desk.buy(B, l.id(), 1, 99);
        assertTrue(said().endsWith("gone]"));
        assertEquals("", w.log.toString());
    }

    @Test
    public void whatCannotBe() {
        w.put(A, 5, 10);
        w.sell(A, 5, 6, new Desk.Draft(false, true, 600, 0, HOUR, HOUR, 1));
        w.run();
        Lot l = only();
        said();
        w.desk.buy(B, l.id(), 1, 100);
        assertEquals("[only-whole]", said());
        coins.put(B, 599D);
        w.desk.buy(B, l.id(), 6, 600);
        assertEquals("[not-enough]", said());
        w.put(C, 7, 15);
        w.desk.buy(C, l.id(), 6, 600);
        assertEquals("[no-room]", said());
        w.sell(A, 5, 1, new Desk.Draft(false, false, 600, 0, HOUR, HOUR, 1));
        w.run();
        assertEquals("[limit]", said());
        assertEquals("it is back in his hand", 4, w.has(A, 5));
        w.sell(A, 5, 1, market(5));
        w.sell(A, 5, 1, market(5));
        assertEquals("[busy]", said());
        w.run();
        w.desk.off(B, l.id());
        w.run();
        assertEquals(2, w.desk.lots().size());
        w.desk.off(A, l.id());
        w.run();
        assertEquals(9, w.has(A, 5));
        assertEquals(1, w.desk.lots().size());
    }

    /** The server dies two times, and in between a thing did not fit: what the first start has made good is not forgotten. */
    @Test
    public void aSecondCrash() throws Exception {
        w.save(A);
        w.save(B);
        w.put(B, 5, 6);
        w.put(B, 6, 3);
        w.save(B);
        w.sell(B, 5, 6, market(60));
        w.run();
        w.desk.off(B, only().id());
        w.run();
        w.sell(B, 6, 3, market(60)); // his file knows nothing of all this
        w.run();
        w.crash();
        w.size = 5; // now the six do not fit any more
        w.join(B, "P2");
        w.rest();
        w.crash();
        w.size = 60;
        w.join(B, "P2");
        w.rest();
        assertEquals("three are on sale, he does not have them as well", 3, w.has(B, 6) + only().amount());
        assertEquals(6, w.has(B, 5) + w.desk.box(B).stream().mapToInt(Store.Box::amount).sum());
    }

    /** It waits in his file, comes back, is put up again, and the file still has it waiting. */
    @Test
    public void putUpTwice() throws Exception {
        w.put(B, 5, 6);
        w.sell(B, 5, 1, market(60));
        w.save(B); // before the database has heard of it
        w.crash();
        w.join(B, "P2");
        w.rest();
        assertEquals(6, w.has(B, 5));
        w.sell(B, 5, 6, market(60));
        w.run();
        w.crash();
        w.join(B, "P2");
        w.rest();
        assertEquals("0 6", w.has(B, 5) + " " + only().amount());
        assertEquals("", w.log.toString());
    }

    /** What is in his file is settled for ever: another thing of the same kind that he has is his. */
    @Test
    public void nothingIsTakenTwice() throws Exception {
        for (int i = 0; i < 3; i++) {
            w.put(B, 5, 1);
            w.sell(B, 5, 1, market(60));
            w.run();
        }
        w.write(B);
        w.run();
        w.put(B, 5, 2);
        w.save(B);
        for (int i = 0; i < 2; i++) {
            w.crash();
            w.join(B, "P2");
            w.rest();
            assertEquals(2, w.has(B, 5));
        }
        assertEquals("", w.log.toString());
        assertEquals(3, w.desk.lots().size());
    }

    /** A title: nobody wants it, and it waits for ever. */
    @Test
    public void somethingThatNeverVanishes() {
        w.put(A, 9, 1);
        w.sell(A, 9, 1, new Desk.Draft(false, true, 100, 0, HOUR, 0, 4));
        w.run();
        clock[0] += 2 * HOUR * 1000;
        w.rest();
        clock[0] += 5000 * HOUR * 1000;
        w.rest();
        assertEquals(1, w.desk.box(A).size());
        assertEquals("he fetches it himself", 0, w.has(A, 9));
        w.desk.take(A, w.desk.box(A).get(0).id(), false);
        w.run();
        assertEquals(1, w.has(A, 9));
    }

    /** Taken out of the box, but there was no room after all: it is what it was before, and its time goes on. */
    @Test
    public void backIntoTheBox() {
        w.put(A, 9, 3);
        w.sell(A, 9, 3, market(100));
        w.run();
        clock[0] += 12 * HOUR * 1000;
        w.rest();
        long until = w.desk.box(A).get(0).until();
        w.desk.take(A, w.desk.box(A).get(0).id(), false);
        w.put(A, 1, 20);
        w.run();
        assertEquals("EXPIRED " + until, w.desk.box(A).get(0).kind() + " " + w.desk.box(A).get(0).until());
        clock[0] = until;
        w.rest();
        assertTrue(w.desk.box(A).isEmpty());
    }

    /** Put up on a server that has more things than this one. */
    @Test
    public void aThingNobodyCanReadHere() {
        w.put(A, 9, 3);
        w.sell(A, 9, 3, bids(100, 10));
        w.run();
        w.desk.bid(B, only().id(), 0, 0);
        w.run();
        w.unreadable = 9;
        clock[0] += HOUR * 1000;
        w.rest();
        said();
        w.desk.take(B, w.desk.box(B).get(0).id(), false);
        assertEquals("[unreadable]", said());
        assertEquals("it stays whole", 3, w.desk.box(B).get(0).amount());
        w.unreadable = 0;
        w.desk.take(B, w.desk.box(B).get(0).id(), false);
        w.run();
        assertEquals(3, w.has(B, 9));
        assertEquals("he is the owner", B, w.owners.get((byte) 9));
    }

    /** News that comes while somebody is in the middle of something is told a moment later. */
    @Test
    public void newsForSomebodyBusy() {
        w.put(A, 9, 3);
        w.put(A, 5, 1);
        w.sell(A, 9, 3, market(100));
        w.run();
        said();
        w.desk.buy(B, only().id(), 1, 34);
        while (!w.said.contains("bought")) {
            w.step();
        }
        w.sell(A, 5, 1, market(7)); // busy now
        w.run();
        assertTrue(w.said.toString(), w.said.stream().anyMatch(s -> s.startsWith("SOLD 1 34")));
    }

    /** A mistake in another plugin, in the middle of an action: nobody stays busy, and nothing is lost. */
    @Test
    public void aMistakeSomewhereElse() {
        w.put(A, 9, 3);
        w.breaks = "put";
        w.sell(A, 9, 3, market(100));
        w.run();
        w.breaks = "";
        w.rest();
        assertFalse(w.desk.busy(A));
        assertEquals(3, only().amount());
        assertEquals(0, w.has(A, 9));
        w.breaks = "bought";
        w.desk.buy(B, only().id(), 3, 100);
        w.run();
        w.breaks = "";
        w.rest();
        assertFalse(w.desk.busy(B));
        assertEquals(3, w.has(B, 9));
        assertEquals(999_900, coins.get(B), 0);
        assertEquals(1_000_100, coins.get(A), 0);
    }

    /** What a server had for itself goes into the shared auction, once, and only after a normal stop. */
    @Test
    public void intoTheSharedAuction() throws Exception {
        w.put(A, 9, 7);
        w.sell(A, 9, 3, market(100));
        w.run();
        w.sell(A, 9, 4, bids(100, 10));
        w.run();
        w.desk.bid(B, w.desk.lots().stream().filter(Lot::bids).findFirst().orElseThrow().id(), 2, 0);
        w.rest();
        File other = dir.newFolder("shared");
        World shared = new World(other, "new", new Random(3), coins, clock);
        shared.rest();
        assertEquals("it was not stopped", -1, shared.store.adopt(w.db));
        assertTrue(w.desk.idle());
        w.store.clean(true, "");
        assertEquals(2, shared.store.adopt(w.db));
        assertEquals("a second time", -2, shared.store.adopt(w.db));
        shared.rest();
        assertEquals(2, shared.desk.lots().size());
        assertTrue(shared.desk.lots().stream().allMatch(l -> l.server().equals("new") && l.seller().equals(A)));
        assertEquals(120, shared.desk.lots().stream().filter(Lot::bids).findFirst().orElseThrow().now());
        w.store.clean(false, "");
        shared.db.close();
    }

    /** A new database after an old one: numbers that others remember are never given again. */
    @Test
    public void numbersOfANewDatabase() throws Exception {
        long id = w.db.change("a", Db.Tx::next);
        World other = new World(dir.newFolder("later"), "x", new Random(1), coins, clock);
        assertTrue(other.db.change("a", Db.Tx::next) > id);
    }

    /** Two at once, on two servers with one database. */
    @Test
    public void twoServers() throws Exception {
        w.options = new Desk.Options(0, 1_000_000_000, false, 30);
        World two = new World(dir.getRoot(), "two", new Random(2), coins, clock);
        two.options = w.options;
        UUID d = new UUID(1, 4);
        coins.put(d, 5000D);
        two.join(d, "D");
        two.rest();
        w.put(A, 5, 6);
        w.sell(A, 5, 6, market(600));
        w.rest();
        two.rest();
        Lot l = only();
        assertNotNull(two.desk.lot(l.id()));
        w.desk.buy(B, l.id(), 6, 600);
        two.desk.buy(d, l.id(), 6, 600);
        while (w.step() | two.step()) { }
        w.rest();
        two.rest();
        w.rest();
        assertEquals("exactly one has them", 6, w.has(B, 5) + two.has(d, 5));
        assertEquals(1_000_600, coins.get(A), 0);
        assertEquals(1_005_000 - 600, coins.get(B) + coins.get(d), 0);
        two.quit(d);
        w.put(A, 6, 2);
        w.sell(A, 6, 2, market(10));
        w.quit(C);
        w.rest();
        two.join(C, "C");
        two.rest();
        two.desk.buy(C, two.desk.lots().iterator().next().id(), 2, 10);
        two.rest();
        assertEquals("she is not on that server, so she hears of it on hers", 1_000_600, coins.get(A), 0);
        w.said.clear();
        w.rest();
        assertEquals(1_000_610, coins.get(A), 0);
        assertTrue(w.said.toString(), w.said.toString().contains("SOLD 2 10 C"));
    }

    @Test
    public void bids() {
        w.put(A, 9, 3);
        w.sell(A, 9, 3, bids(1000, 100));
        w.run();
        Lot l = only();
        said();
        w.desk.bid(A, l.id(), 0, 0);
        assertEquals("[own]", said());
        w.desk.bid(B, l.id(), 0, 0);
        w.rest();
        assertEquals("[bid]", said());
        assertEquals("the first cell is the start", 999_000, coins.get(B), 0);
        w.desk.bid(C, l.id(), 0, 0);
        assertEquals("[changed]", said());
        w.desk.bid(C, l.id(), 4, 1);
        w.rest();
        assertEquals("[bid, OUTBID 3 1000 P3]", said());
        assertEquals("he has his coins again", 1_000_000, coins.get(B), 0);
        assertEquals(1_000_000 - 1400, coins.get(C), 0);
        l = only();
        assertEquals("P2 P3 P3 null", l.at(0).name() + " " + l.at(1).name() + " " + l.at(4).name() + " " + l.at(5));
        w.desk.bid(C, l.id(), 6, 5);
        w.rest();
        assertEquals("only what is on top", 1_000_000 - 1600, coins.get(C), 0);
        w.desk.off(A, l.id());
        assertEquals("[bid, has-bids]", said());
        w.quit(A);
        clock[0] += HOUR * 1000;
        w.rest();
        assertEquals(3, w.has(C, 9));
        assertEquals("paid while he is away", 1_001_600, coins.get(A), 0);
        said();
        w.join(A, "P1");
        w.rest();
        assertEquals("[away SOLD 3 1600 P3]", said());
        assertEquals("", w.log.toString());
    }

    @Test
    public void bidsHaveAnEnd() {
        coins.put(B, 5e9);
        w.put(A, 9, 1);
        w.sell(A, 9, 1, bids(50_000_000, 5_000_000));
        w.run();
        said();
        w.desk.bid(B, only().id(), 191, 0);
        assertEquals("[too-much]", said());
        w.desk.bid(B, only().id(), 190, 0);
        w.rest();
        assertEquals(1_000_000_000, only().now());
        assertEquals(4e9, coins.get(B), 0);
    }

    @Test
    public void nobodyWantsIt() {
        w.put(A, 9, 3);
        w.sell(A, 9, 1, bids(1000, 100));
        w.run();
        w.sell(A, 9, 2, market(100));
        w.run();
        said();
        clock[0] += 12 * HOUR * 1000;
        w.rest();
        assertEquals("[EXPIRED 1 0 , EXPIRED 2 0 ]", said());
        assertTrue(w.desk.lots().isEmpty());
        assertEquals("they do not come by themselves", 0, w.has(A, 9));
        assertEquals(2, w.desk.box(A).size());
        w.desk.take(B, w.desk.box(A).get(0).id(), false);
        w.run();
        assertEquals("[gone]", said());
        w.desk.take(A, w.desk.box(A).get(0).id(), false);
        w.run();
        assertEquals(1, w.desk.box(A).size());
        clock[0] += 24 * HOUR * 1000;
        w.rest();
        assertTrue("after a day it is gone", w.desk.box(A).isEmpty());
        assertTrue(w.has(A, 9) == 1 || w.has(A, 9) == 2);
    }

    /** Full, or away: what is paid waits for ever. */
    @Test
    public void whatIsWonDoesNotVanish() {
        w.put(A, 9, 3);
        w.sell(A, 9, 3, bids(1000, 100));
        w.run();
        w.desk.bid(B, only().id(), 0, 0);
        w.run();
        w.put(B, 1, 19);
        clock[0] += HOUR * 1000;
        w.rest();
        assertEquals(0, w.has(B, 9));
        clock[0] += 1000 * HOUR * 1000;
        w.rest();
        assertEquals(1, w.desk.box(B).size());
        w.quit(B);
        w.size = 40;
        w.join(B, "P2");
        w.rest();
        assertEquals(3, w.has(B, 9));
    }

    @Test
    public void pebbles() throws Exception {
        w.stones.has.put(A, 10);
        w.desk.sell(A, new Desk.Draft(false, false, 500, 0, 1800, 3 * HOUR, 4), 10);
        w.run();
        Lot l = only();
        assertTrue(l.pebble());
        assertEquals(10, w.stones.stored);
        w.desk.buy(B, l.id(), 3, 150);
        w.rest();
        assertEquals("3 7", w.stones.has.get(B) + " " + w.stones.stored);
        clock[0] += 1800 * 1000;
        w.rest();
        assertEquals(7, w.desk.box(A).get(0).amount());
        clock[0] += 3 * HOUR * 1000;
        w.rest();
        assertEquals("0 7 0", w.stones.stored + " " + w.stones.gone + " " + w.desk.box(A).size());
    }

    @Test
    public void aBankThatRefuses() {
        w.put(A, 5, 6);
        w.sell(A, 5, 6, market(600));
        w.run();
        said();
        w.bankRefuses = true;
        w.desk.buy(B, only().id(), 2, 200);
        w.run();
        assertEquals("[failed]", said());
        assertEquals("they are in the lot again", "6 600", only().amount() + " " + only().price());
        w.bankRefuses = false;
        w.desk.buy(B, only().id(), 6, 600);
        w.bankRefuses = false;
        w.rest();
        assertEquals(1_000_600, coins.get(A), 0);
    }

    /** Only with a real shared database: a name belongs to one server. */
    @Test
    public void oneNameOneServer() throws Exception {
        if (World.MYSQL == null) {
            return;
        }
        Store one = new Store(w.db, "same");
        assertTrue(one.mine("t1", ""));
        assertTrue("again and again", one.mine("t1", ""));
        assertFalse("another one", one.mine("t2", "t0"));
        assertTrue("the same one after a restart", one.mine("t3", "t1"));
        assertFalse("and the one from before is out", one.mine("t1", ""));
        one.clean(true, "t3");
        assertTrue(one.mine("t9", ""));
    }

    @Test
    public void aNewId() throws Exception {
        w.put(A, 5, 6);
        w.sell(A, 5, 2, market(600));
        w.run();
        w.sell(A, 5, 4, bids(10, 5));
        w.run();
        Lot l = w.desk.lots().stream().filter(Lot::bids).findFirst().orElseThrow();
        w.desk.bid(B, l.id(), 0, 0);
        w.rest();
        w.quit(A);
        w.quit(B);
        UUID a = new UUID(5, 1);
        UUID b = new UUID(5, 2);
        assertTrue(w.store.move(A, a) && w.store.move(B, b));
        assertFalse(w.store.move(A, a));
        w.rest();
        assertTrue(w.desk.lots().stream().allMatch(x -> x.seller().equals(a)));
        assertEquals(b, w.desk.lot(l.id()).top().who());
        clock[0] += 13 * HOUR * 1000;
        w.rest();
        assertEquals(4, w.desk.box(b).get(0).amount());
        assertEquals(10, coins.get(a), 0);
    }

    /** The database is away for a while in the middle of everything. */
    @Test
    public void noDatabase() throws Exception {
        w.put(A, 5, 6);
        w.sell(A, 5, 2, market(600));
        w.db.close();
        File file = new File(dir.getRoot(), "auction.db");
        if (World.MYSQL != null) {
            return;
        }
        File away = new File(dir.getRoot(), "away.db");
        new File(dir.getRoot(), "auction.db-wal").delete();
        assertTrue(file.renameTo(away));
        assertTrue(file.mkdir()); // nobody can open this
        w.run();
        assertTrue(said().contains("down"));
        assertTrue(w.log.toString().contains("cannot be used"));
        w.sell(A, 5, 1, market(5));
        assertEquals("[down]", said());
        assertTrue(file.delete() && away.renameTo(file));
        w.db.close();
        w.rest();
        assertTrue(w.log.toString().contains("works again"));
        w.rest();
        assertEquals("nothing is lost", 6, w.has(A, 5) + w.desk.lots().stream().mapToInt(Lot::amount).sum());
        assertFalse(w.desk.busy(A));
    }

    // ---------------------------------------------------------------- anything

    /** Six players, two servers, everything at random, and servers that die between any two steps: nothing comes or goes. */
    @Test
    public void anything() throws Exception {
        String many = System.getenv("AUCTION_RUNS"); // more of them by hand
        int runs = (many != null ? Integer.parseInt(many) : World.MYSQL == null ? 25 : 4);
        for (int seed = 1; seed <= runs; seed++) {
            anything(seed);
        }
        assertTrue(allCrashes + " crashes in " + runs + " runs", allCrashes > 8 * runs);
    }

    private int allCrashes;

    private void anything(int seed) throws Exception {
        File folder = dir.newFolder("run" + seed);
        Random r = new Random(seed);
        Map<UUID, Double> coins = new HashMap<>();
        long[] clock = {1_700_000_000_000L};
        World[] all = {new World(folder, "one", r, coins, clock), new World(folder, "two", r, coins, clock)};
        Desk.Options linked = new Desk.Options(0, 1_000_000_000, false, 30);
        List<UUID> who = new ArrayList<>();
        Map<UUID, World> where = new HashMap<>();
        for (int i = 0; i < 6; i++) {
            UUID u = new UUID(9, i);
            who.add(u);
            coins.put(u, 100_000D);
            World at = all[i % 2];
            where.put(u, at);
            at.join(u, "N" + i);
        }
        for (World x : all) {
            x.options = linked;
            x.rest();
        }
        for (UUID u : who) {
            for (int t = 1; t <= 3; t++) {
                where.get(u).put(u, t, 5);
            }
            where.get(u).stones.has.put(u, 20);
            where.get(u).save(u);
        }
        int crashes = 0;
        int sold = 0;
        for (int i = 0; i < 2500; i++) {
            UUID u = who.get(r.nextInt(who.size()));
            World at = where.get(u);
            boolean here = at.sessions.containsKey(u);
            List<Lot> lots = new ArrayList<>(at.desk.lots());
            Lot l = lots.isEmpty() ? null : lots.get(r.nextInt(lots.size()));
            switch (r.nextInt(14)) {
                case 0, 1 -> {
                    int t = 1 + r.nextInt(3);
                    if (here && !at.desk.busy(u) && at.has(u, t) > 0) {
                        at.sell(u, t, 1 + r.nextInt(at.has(u, t)), r.nextBoolean() ? market(1 + r.nextInt(3000)) : new Desk.Draft(true, true, 1 + r.nextInt(500), 1 + r.nextInt(100), 60 + r.nextInt(600), 60, 4));
                    }
                }
                case 2, 3, 4 -> {
                    if (here && l != null) {
                        int n = 1 + r.nextInt(l.amount());
                        at.desk.buy(u, l.id(), n, l.cost(n));
                    }
                }
                case 5, 6 -> {
                    if (here && l != null) {
                        at.desk.bid(u, l.id(), l.free() + r.nextInt(4), l.free());
                    }
                }
                case 7 -> {
                    if (here && l != null) {
                        at.desk.off(u, l.id());
                    }
                }
                case 8 -> {
                    if (here && !at.desk.box(u).isEmpty()) {
                        at.desk.take(u, at.desk.box(u).get(0).id(), false);
                    }
                }
                case 9 -> {
                    if (here) {
                        if (r.nextBoolean()) {
                            if (r.nextBoolean()) {
                                at.save(u);
                            } else {
                                at.write(u);
                            }
                        } else {
                            at.quit(u);
                        }
                    } else {
                        at.join(u, "N" + who.indexOf(u));
                    }
                }
                case 10 -> {
                    clock[0] += r.nextInt(120_000);
                    at.desk.tick();
                }
                case 11 -> {
                    if (here && !at.desk.busy(u) && at.stones.has.getOrDefault(u, 0) > 0) {
                        at.desk.sell(u, new Desk.Draft(false, false, 1 + r.nextInt(300), 0, 300, 300, 4), 1 + r.nextInt(at.stones.has.get(u)));
                    }
                }
                case 12 -> at.bankRefuses = r.nextInt(4) == 0;
                default -> {
                    if (r.nextInt(12) == 0) {
                        at.crash();
                        crashes++;
                    }
                }
            }
            for (int k = r.nextInt(6); k > 0; k--) {
                all[r.nextInt(2)].step();
            }
        }
        for (World x : all) {
            x.bankRefuses = false;
            x.run();
        }
        clock[0] += 70_000;
        for (UUID u : who) {
            World at = where.get(u);
            if (!at.sessions.containsKey(u)) {
                at.join(u, "N" + who.indexOf(u));
            }
        }
        for (int i = 0; i < 4; i++) {
            for (World x : all) {
                x.rest();
            }
        }
        for (World x : all) { // something may have lapsed in the very last moment on the other one
            x.desk.settle();
            x.run();
        }
        String at = "seed " + seed + ", " + crashes + " crashes: " + all[0].log + all[1].log;
        for (int t = 1; t <= 3; t++) {
            assertEquals(at + " thing " + t, 30, all[0].things(t) + all[1].things(t) + World.stored(all[0].store, all[0].db, t));
        }
        assertEquals(at + " coins", 600_000, Math.round(coins.values().stream().mapToDouble(d -> d).sum()) + World.owed(all[0].db));
        assertEquals(at + " pebbles", 120, all[0].stones.all() + all[1].stones.all());
        for (World x : all) {
            assertTrue(at + x.purse.left(), x.purse.left().isEmpty());
            assertTrue(at + x.name + x.store.deals() + x.store.claimed() + x.store.waiting() + x.store.delivering() + x.store.discarding(), x.store.deals().isEmpty() && x.store.claimed().isEmpty() && x.store.waiting().isEmpty() && x.store.delivering().isEmpty() && x.store.discarding().isEmpty());
            for (UUID u : who) {
                assertFalse(at + u, x.desk.busy(u));
            }
            long inLots = all[0].db.look(tx -> tx.all("SELECT amount FROM {p}lots WHERE state = 1 AND pebble = 1 AND server = ?", r2 -> r2.getLong(1), x.name)).stream().mapToLong(n -> n).sum()
                    + all[0].db.look(tx -> tx.all("SELECT amount FROM {p}box WHERE state = 1 AND pebble = 1 AND server = ?", r2 -> r2.getLong(1), x.name)).stream().mapToLong(n -> n).sum();
            assertEquals(at + " pebbles in the store", inLots, x.stones.stored);
            sold += x.said.stream().filter(s -> s.equals("bought")).count();
        }
        assertTrue(at + sold + " sold", sold > 20 && crashes > 0);
        allCrashes += crashes;
        assertFalse(at, at.contains("should not have"));
        for (World x : all) {
            x.db.close();
        }
    }
}
