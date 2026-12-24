package me.tearsmilk.buyerfy.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MarketTest {

    private static final long MONDAY = ZonedDateTime.parse("2026-12-21T00:00:00Z").toInstant().toEpochMilli();
    private static final long HOUR = 3600_000L;
    private static final long WEEK = 168 * HOUR;

    private final UUID a = new UUID(1, 1);
    private final UUID b = new UUID(1, 2);
    private final List<String> log = new ArrayList<>();
    private Rules rules;
    private List<Goods> goods;
    private List<Goods> pool;
    private Market market;
    private long now = MONDAY + 30 * HOUR;

    @Before
    public void start() {
        rules = new Rules();
        rules.zone = ZoneId.of("UTC");
        rules.week = new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, rules.zone);
        rules.hot = false;
        rules.demand = false;
        rules.limitRotation = 0;
        goods = new ArrayList<>(Arrays.asList(one("COAL", 2, 2, -1), one("IRON", 4, 6, 100), one("GEM", 40, 40, 10)));
        pool = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            pool.add(new Goods("S" + i, "ITEM" + i, Goods.Match.PLAIN, 10, 10, "g" + i % 5, 50, -1, "", 10, false, 0, 64, ""));
        }
        market = fresh();
        market.configure(rules, goods, pool, now);
        market.tick(now);
    }

    private static Goods one(String key, double min, double max, int limit) {
        return new Goods(key, key, Goods.Match.PLAIN, min, max, "ores", limit, -1, "", 10, false, 0, 64, "");
    }

    private Market fresh() {
        return new Market(log::add, new Random(7));
    }

    private Deal sell(UUID who, String key, int n) {
        return market.reserve(who, 1, false, false, "", Collections.singletonList(new Want(n).as(key, false, null)), false, now);
    }

    private Deal sellSeason(UUID who, String key, int n, String week, double rank) {
        return market.reserve(who, rank, false, false, "", Collections.singletonList(new Want(n).as(key, true, week)), false, now);
    }

    private Sale finish(Deal d) throws IOException {
        assertNull(String.valueOf(d.no), d.no);
        Sale s = market.sale(d, UUID.randomUUID().toString().substring(0, 8), "Player", "builtin", now);
        market.taken(s);
        market.paid(d, s);
        return s;
    }

    private int left(UUID who, String key, boolean season) {
        return market.offer(key, season, who, false, now).left;
    }

    /** What the server knows after it was killed: an old snapshot and the lines behind it. */
    private Market killed(YamlConfiguration snapshot, int from) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(snapshot.saveToString());
        List<String> lines = new ArrayList<>(log.subList(from, log.size()));
        Market m = fresh();
        assertEquals(Collections.emptyList(), m.load(y));
        m.prepare(rules, goods);
        lines.forEach(l -> m.replay(l.split("\t", -1)));
        m.configure(rules, goods, pool, now);
        return m;
    }

    private YamlConfiguration snapshot() {
        YamlConfiguration y = market.snapshot(() -> "here");
        assertNotNull(y);
        return y;
    }

    // ---------------------------------------------------------------- normal goods

    @Test
    public void limitsHoldAcrossSalesAndStartAgainWithNewPrices() throws Exception {
        assertEquals(60, finish(sell(a, "IRON", 60)).amount());
        Deal d = sell(a, "IRON", 60);
        assertEquals(40, d.amount());
        assertEquals(20, d.over);
        finish(d);
        assertEquals(Deal.No.LIMIT, sell(a, "IRON", 1).no);
        assertEquals("others have their own", 100, left(b, "IRON", false));
        now += HOUR;
        assertEquals(Collections.singletonList(Market.Change.ROTATION), market.tick(now));
        assertEquals(100, left(a, "IRON", false));
    }

    @Test
    public void theDayLimitOutlivesARotation() throws Exception {
        rules.limitDay = 130;
        finish(sell(a, "COAL", 100));
        now += 2 * HOUR;
        market.tick(now);
        assertEquals(30, sell(a, "COAL", 64).amount());
    }

    @Test
    public void aCancelledSaleLeavesNoTrace() {
        rules.demand = true;
        String before = market.describe(a, now);
        Deal d = sell(a, "IRON", 100);
        assertNotEquals(before, market.describe(a, now));
        market.cancel(d);
        market.cancel(d);
        assertEquals(before, market.describe(a, now));
    }

    @Test
    public void sillyAmounts() {
        assertNotNull(sell(a, "COAL", 0).no);
        assertNotNull(sell(a, "COAL", -5).no);
        assertEquals(Deal.No.NOT_BOUGHT, sell(a, "NOTHING", 5).no);
        goods.add(one("DUST", 0.001, 0.001, -1));
        market.configure(rules, goods, pool, now);
        assertEquals(Deal.No.TOO_LITTLE, sell(a, "DUST", 3).no);
        assertNotNull("nothing is left open", market.snapshot(() -> ""));
    }

    @Test
    public void demandIsSharedAndComesBack() throws Exception {
        rules.demand = true;
        rules.demandDrop = 1;
        rules.demandRecovery = 0.5;
        assertEquals(2, market.offer("COAL", false, a, false, now).price, 1e-9);
        double first = finish(sell(a, "COAL", 640)).sum;
        assertEquals(1.8, market.offer("COAL", false, b, false, now).price, 1e-9);
        assertTrue(finish(sell(b, "COAL", 640)).sum < first);
        now += 20 * 60000L;
        assertEquals("20 down, 10 back", 1.8, market.offer("COAL", false, a, false, now).price, 1e-9);
        finish(sell(a, "COAL", 64000));
        assertEquals("the floor", 1.2, market.offer("COAL", false, a, false, now).price, 1e-9);
    }

    /** Two regions of Folia sell at the same time: together they get what one seller would. */
    @Test
    public void manyThreadsMakeNoMoney() throws Exception {
        rules.demand = true;
        Market other = fresh();
        other.configure(rules, goods, pool, now);
        double want = Pricing.sum(2, 8000, 0, rules.step(goods.get(0)), rules.most());
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        double[] sums = new double[8];
        AtomicInteger gems = new AtomicInteger();
        for (int t = 0; t < 8; t++) {
            int me = t;
            Thread x = new Thread(() -> {
                try {
                    go.await();
                    for (int i = 0; i < 100; i++) {
                        Deal d = market.reserve(new UUID(5, me), 1, false, false, "", Collections.singletonList(new Want(10).as("COAL", false, null)), false, now);
                        sums[me] += d.parts.get(0).sum;
                        market.cancel(null == d.no && i % 10 == 9 ? again(d) : d.no == null ? done(d) : d);
                        Deal g = market.reserve(a, 1, false, false, "", Collections.singletonList(new Want(1).as("GEM", false, null)), false, now);
                        gems.addAndGet(g.no == null ? done(g).amount() : 0);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            threads.add(x);
            x.start();
        }
        go.countDown();
        for (Thread x : threads) {
            x.join();
        }
        assertEquals(want, Arrays.stream(sums).sum(), 0.001);
        assertEquals("one limit for one player, whatever thread", 10, gems.get());
        assertNotNull(market.snapshot(() -> ""));
    }

    private Deal done(Deal d) {
        try {
            finish(d);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return d;
    }

    private Deal again(Deal d) {
        return done(d);
    }

    @Test
    public void ranksAndBoosters() throws Exception {
        market.boost(a, 2, 10, now);
        market.boost(Market.ALL, 1.5, 5, now);
        assertEquals(3.75, market.multiplier(a, 1.25, now), 1e-9);
        assertEquals(1.5, market.multiplier(b, 1, now), 1e-9);
        assertEquals(7.5, market.reserve(a, 1.25, false, false, "", Collections.singletonList(new Want(1).as("COAL", false, null)), false, now).total, 1e-9);
        assertEquals("the one for all is over", 2.5, market.multiplier(a, 1.25, now + 5 * 60000L), 1e-9);
        assertEquals(1.25, market.multiplier(a, 1.25, now + 10 * 60000L), 1e-9);
        rules.boostersMultiply = false;
        assertEquals(2, market.multiplier(a, 1.25, now), 1e-9);
    }

    @Test
    public void rotationKeepsItsPace() {
        long left = market.rotationTime(now);
        assertEquals(HOUR, left);
        market.tick(now + HOUR + 700);
        assertEquals("late by 700 ms, not later every time", HOUR - 700, market.rotationTime(now + HOUR + 700));
        market.tick(now + 50 * HOUR);
        assertEquals(HOUR, market.rotationTime(now + 50 * HOUR));
        assertTrue("a clock that is set back does not stop it", market.rotationTime(now) >= 0);
        market.tick(now);
        assertEquals(HOUR, market.rotationTime(now));
    }

    @Test
    public void onlySomeGoodsAtATime() {
        rules.rotationItems = 2;
        goods.add(new Goods("KEEP", "KEEP", Goods.Match.PLAIN, 1, 1, "x", -1, -1, "", 10, true, 0, 64, ""));
        market.configure(rules, goods, pool, now);
        for (int i = 0; i < 20; i++) {
            market.rotate(now);
            assertEquals(2, market.prices(false).size());
            assertTrue(market.prices(false).containsKey("KEEP"));
        }
    }

    @Test
    public void editsOfPricesCount() {
        goods.set(0, one("COAL", 5, 5, -1));
        market.configure(rules, goods, pool, now);
        assertEquals(5, market.prices(false).get("COAL"), 0);
        double iron = market.prices(false).get("IRON");
        market.configure(rules, goods, pool, now);
        assertEquals("a reload does not roll prices", iron, market.prices(false).get("IRON"), 0);
        goods.remove(1);
        market.configure(rules, goods, pool, now);
        assertNull(market.offer("IRON", false, a, false, now));
    }

    // ---------------------------------------------------------------- the season

    @Test
    public void onePriceForAll() throws Exception {
        rules.demand = true;
        String key = market.prices(true).keySet().iterator().next();
        market.boost(a, 5, 60, now);
        market.boost(Market.ALL, 3, 60, now);
        Deal rich = sellSeason(a, key, 20, null, 1.5);
        Deal poor = sellSeason(b, key, 20, null, 1);
        assertEquals(240, rich.total, 1e-9);
        assertEquals(rich.total, poor.total, 0);
        finish(rich);
        finish(poor);
        assertEquals("no demand", 12, market.offer(key, true, b, false, now).price, 0);
        assertEquals(30, left(a, key, true));
    }

    @Test
    public void theWeekChangesOnceAndOnTime() throws Exception {
        String key = market.prices(true).keySet().iterator().next();
        String week = market.week();
        finish(sellSeason(a, key, 50, week, 1));
        assertEquals(Deal.No.LIMIT, sellSeason(a, key, 1, week, 1).no);
        now = MONDAY + WEEK - 1;
        market.tick(now);
        assertEquals(week, market.week());
        assertEquals(1, market.seasonTime(now));
        now++;
        // nobody has called tick yet: the sale itself notices the change
        Deal late = sellSeason(a, key, 1, week, 1);
        assertEquals(Deal.No.CHANGED, late.no);
        assertEquals("2026-12-28", market.week());
        assertEquals(1, market.tick(now).stream().filter(c -> c == Market.Change.SEASON).count());
        assertEquals("told once", 0, market.tick(now + 1000).stream().filter(c -> c == Market.Change.SEASON).count());
        assertFalse("never twice in a row", market.prices(true).containsKey(key));
        String fresh = market.prices(true).keySet().iterator().next();
        assertEquals(50, left(a, fresh, true));
    }

    @Test
    public void aRestartInTheWeekChangesNothing() throws Exception {
        String key = market.prices(true).keySet().iterator().next();
        finish(sellSeason(a, key, 30, null, 1));
        market.seasonPrice(key, 99);
        YamlConfiguration y = snapshot();
        pool.replaceAll(g -> new Goods(g.key, g.item, g.match, 77, 77, g.category, g.limit, -1, "", 10, false, 0, 64, "")); // for the next week
        now += 50 * HOUR;
        Market m = killed(y, log.size());
        assertEquals(market.prices(true), m.prices(true));
        assertEquals(99, m.prices(true).get(key), 0);
        assertEquals(20, m.offer(key, true, a, false, now).left);
        assertFalse(m.tick(now).contains(Market.Change.SEASON));
    }

    @Test
    public void missedWeeksAreOneChange() throws Exception {
        YamlConfiguration y = snapshot();
        now += 3 * WEEK;
        Market m = killed(y, log.size());
        assertEquals("2027-01-11", m.week());
        assertEquals(1, m.tick(now).stream().filter(c -> c == Market.Change.SEASON).count());
        Market never = fresh();
        never.configure(rules, goods, pool, now);
        assertEquals("a server that was there all the time has the same goods", never.prices(true), m.prices(true));
    }

    @Test
    public void aClockSetBackGivesNothingTwice() throws Exception {
        now += WEEK;
        market.tick(now);
        String key = market.prices(true).keySet().iterator().next();
        String week = market.week();
        finish(sellSeason(a, key, 50, null, 1));
        rules.limitDay = 10;
        finish(sell(a, "COAL", 10));
        now -= WEEK;
        market.tick(now);
        assertEquals(week, market.week());
        assertEquals(Deal.No.LIMIT, sellSeason(a, key, 1, null, 1).no);
        assertEquals(Deal.No.LIMIT, sell(a, "COAL", 1).no);
        assertEquals("the change after the week that is known", 2 * WEEK - 30 * HOUR, market.seasonTime(now));
    }

    @Test
    public void rotateByCommand() throws Exception {
        String key = market.prices(true).keySet().iterator().next();
        String week = market.week();
        finish(sellSeason(a, key, 50, null, 1));
        assertTrue(market.rotateSeason(now));
        assertNotEquals(week, market.week());
        assertFalse(market.prices(true).containsKey(key));
        String second = market.prices(true).keySet().toString();
        assertEquals(Deal.No.CHANGED, sellSeason(b, key, 1, week, 1).no);
        YamlConfiguration y = snapshot();
        assertEquals("a restart keeps it", second, killed(y, log.size()).prices(true).keySet().toString());
        now += WEEK;
        market.tick(now);
        Market other = fresh();
        other.configure(rules, goods, pool, now);
        assertEquals("the next week is the usual one again", other.prices(true), market.prices(true));
    }

    @Test
    public void aBrokenFileKeepsTheWeek() throws Exception {
        String before = market.prices(true).toString();
        YamlConfiguration y = snapshot();
        pool = null;
        Market m = killed(y, log.size());
        assertEquals(before, m.prices(true).toString());
        assertNull(m.reserve(a, 1, false, false, "", Collections.singletonList(new Want(1).as(m.prices(true).keySet().iterator().next(), true, null)), false, now).no);
        now += WEEK;
        assertEquals("nothing to choose from", 0, m.offers(true, a, false, now).size());
        start(); // the file is correct again: the goods come, the limits of the week stay
        assertEquals(7, market.prices(true).size());
    }

    @Test
    public void seasonalAndNormalAtOnce() throws Exception {
        String key = market.prices(true).keySet().iterator().next();
        Want w = new Want(80).as(key, true, null).as("COAL", false, null);
        Deal d = market.reserve(a, 1, false, false, "", Collections.singletonList(w), false, now);
        assertEquals("50 at 12, the rest at 2", 660, d.total, 1e-9);
        assertEquals(80, d.amount());
        market.cancel(d);
        Deal vip = market.reserve(a, 10, false, false, "", Collections.singletonList(w), false, now);
        assertEquals("what pays more comes first", 1600, vip.total, 1e-9);
    }

    // ---------------------------------------------------------------- crashes

    @Test
    public void theLogBringsAnOldSnapshotUpToDate() throws Exception {
        rules.demand = true;
        YamlConfiguration y = snapshot();
        int from = log.size();
        String key = market.prices(true).keySet().iterator().next();
        finish(sell(a, "IRON", 70));
        now += 5000;
        finish(sellSeason(a, key, 30, null, 1));
        market.boost(b, 2, 600, now);
        now += HOUR;
        market.tick(now);
        finish(sell(a, "IRON", 40));
        Deal refused = sell(a, "GEM", 5);
        Sale s = market.sale(refused, "x", "Player", "builtin", now);
        market.taken(s);
        market.refused(refused, s);
        market.hot("GEM", now);
        Market m = killed(y, from);
        assertEquals(market.prices(false), m.prices(false));
        assertEquals(60, m.offer("IRON", false, a, false, now).left);
        assertEquals(10, m.offer("GEM", false, a, false, now).left);
        assertEquals(20, m.offer(key, true, a, false, now).left);
        assertEquals(market.earned(a, "builtin"), m.earned(a, "builtin"), 0);
        assertEquals(140, m.sold(a, false));
        assertEquals(30, m.sold(a, true));
        assertEquals(2, m.multiplier(b, 1, now), 0);
        assertEquals(0, m.unsure().size());
        assertEquals(market.offer("IRON", false, a, false, now).price, m.offer("IRON", false, a, false, now).price, 1e-6);
    }

    /** Killed between two lines: every state is known, and settling it twice changes nothing. */
    @Test
    public void aSaleThatWasCutOff() throws Exception {
        YamlConfiguration y = snapshot();
        int from = log.size();
        Deal d = sell(a, "IRON", 70);
        Sale s = market.sale(d, "cut", "Player", "builtin", now);
        assertNull("no snapshot in the middle of a sale", market.snapshot(() -> ""));
        Market noLine = killed(y, from);
        assertTrue("only the data of the player knows it", noLine.missing(s));
        noLine.found(Sale.read(s.line().split("\t", -1)));
        assertFalse(noLine.missing(s));
        assertEquals(1, noLine.unsure().size());
        assertEquals(30, noLine.offer("IRON", false, a, false, now).left);

        log.subList(from, log.size()).clear();
        s.before = 5;
        market.taken(s);
        Market open = killed(y, from);
        assertFalse(open.missing(s));
        assertTrue(open.unsure(a));
        Sale found = open.unsure().get(0);
        assertEquals(5, found.before, 0);
        assertEquals(0, open.earned(a, "builtin"), 0);
        open.settled(found);
        open.settled(found);
        assertEquals(s.sum, open.earned(a, "builtin"), 1e-9);
        assertEquals("and the log knows it", 0, killed(y, from).unsure().size());
    }

    /** Refused, and killed before or after the items were back in the data of the player. */
    @Test
    public void refusedAndCutOff() throws Exception {
        for (boolean back : new boolean[] {true, false}) {
            log.clear();
            start();
            log.clear();
            YamlConfiguration y = snapshot();
            Sale s = market.sale(sell(a, "IRON", 70), "no", "Player", "builtin", now);
            market.taken(s);
            market.returning(s);
            market = killed(y, 0);
            assertFalse("nobody pays it by itself", market.unsure(a));
            market = killed(snapshot(), log.size());
            Sale found = market.returning(a).get(0);
            market.returned(found, back);
            assertEquals(back ? 100 : 30, left(a, "IRON", false));
            assertEquals(!back, market.unsure(a));
            assertEquals("also when the server dies before anything is paid", back ? 0 : 1, killed(y, 0).unsure().size());
            if (!back) {
                market.again(found, 3);
            }
            Market m = killed(y, 0);
            assertEquals(back ? 0 : 1, m.unsure().size());
            assertEquals(0, m.returning(a).size());
            assertEquals(back ? 100 : 30, m.offer("IRON", false, a, false, now).left);
        }
    }

    @Test
    public void aStartInTheFarFutureIsForgiven() throws Exception {
        now += 200 * WEEK;
        market.tick(now);
        rules.limitDay = 5;
        finish(sell(a, "COAL", 5));
        now -= 200 * WEEK;
        assertTrue(market.tick(now).contains(Market.Change.SEASON));
        assertEquals("2026-12-21", market.week());
        assertEquals(5, sell(a, "COAL", 5).amount());
    }

    @Test
    public void unsureSalesOutliveSnapshots() throws Exception {
        YamlConfiguration y = snapshot();
        int from = log.size();
        market.taken(market.sale(sell(a, "IRON", 70), "cut", "Player", "vault", now));
        market = killed(y, from);
        Market later = killed(snapshot(), log.size());
        assertEquals("cut", later.unsure().get(0).id);
    }

    @Test
    public void damagedLinesAreSkippedAlone() {
        for (String bad : new String[] {"S\tx\t5", "S\tid\t5\t" + a + "\tN\tvault\t1\t2\t3\t4\t2026-12-22", "W", "T\t5\tx\tq=1", "K\tz\t1\t2", "D"}) {
            String before = market.describe(a, now);
            try {
                market.replay(bad.split("\t", -1));
            } catch (RuntimeException e) {
                // reported by the caller
            }
            assertEquals(bad, before, market.describe(a, now));
        }
    }

    @Test
    public void theLogMayRefuse() {
        Market full = new Market(line -> {
            if (line.startsWith("S")) {
                throw new IOException("disk full");
            }
        }, new Random(1));
        full.configure(rules, goods, pool, now);
        Deal d = full.reserve(a, 1, false, false, "", Collections.singletonList(new Want(5).as("COAL", false, null)), false, now);
        try {
            full.taken(full.sale(d, "x", "P", "vault", now));
            throw new AssertionError("it said nothing");
        } catch (IOException e) {
            full.cancel(d);
        }
        assertEquals(0, full.earned(a, "vault"), 0);
        assertNotNull(full.snapshot(() -> ""));
    }

    // ---------------------------------------------------------------- a new id

    @Test
    public void everythingGoesWithTheNewId() throws Exception {
        String key = market.prices(true).keySet().iterator().next();
        finish(sell(a, "IRON", 60));
        finish(sellSeason(a, key, 30, null, 1));
        finish(sell(b, "IRON", 30));
        market.boost(a, 2, 60, now);
        double all = market.earned(a, "builtin") + market.earned(b, "builtin");
        YamlConfiguration y = snapshot();
        int from = log.size();
        assertTrue(market.move(a, b));
        assertFalse("again: nothing", market.move(a, b));
        for (Market m : Arrays.asList(market, killed(y, from))) {
            assertEquals(all, m.earned(b, "builtin"), 1e-6);
            assertEquals(0, m.earned(a, "builtin"), 0);
            assertEquals(10, m.offer("IRON", false, b, false, now).left);
            assertEquals(20, m.offer(key, true, b, false, now).left);
            assertEquals(2, m.multiplier(b, 1, now), 0);
        }
    }

    @Test
    public void topAndNames() throws Exception {
        finish(sell(a, "COAL", 5));
        Deal d = sell(b, "COAL", 50);
        Sale s = market.sale(d, "y", "Second|x", "builtin", now);
        market.taken(s);
        market.paid(d, s);
        assertEquals("Second|x", market.top("builtin", 10).get(0).getKey());
        assertEquals(1, market.top("builtin", 1).size());
        assertEquals(0, market.top("vault", 10).size());
        assertEquals(b, market.find("second|X"));
    }
}
