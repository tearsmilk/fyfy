package me.tearsmilk.buyerfy.trade;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class TradeTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private static TradeRules bundled() {
        List<TradeRules.Pooled> items = Arrays.asList(new TradeRules.Pooled("COAL", 1, 2, -1, Collections.singletonList("ores")),
                new TradeRules.Pooled("TORCH", 9, 9, -1, Collections.<String>emptyList()));
        return new TradeRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/trade.yml")), items, k -> true);
    }

    @Test
    public void theBundledFileAndItsPlaces() {
        TradeRules r = bundled();
        assertEquals(new ArrayList<String>(), r.problems);
        assertEquals(Arrays.asList(2, 3, 4, 5, 6, 11, 12, 13, 14, 15), r.ordinary.places());
        assertEquals(Arrays.asList(30, 31, 32, 29, 33), r.special.places());
        assertEquals(Integer.valueOf(25), r.ordinary.locked.get(15));
        assertEquals(Integer.valueOf(24), r.special.locked.get(33));
        assertTrue("items.yml goods are ordinary goods too", r.ordinary.pool.stream().anyMatch(p -> p.key.equals("COAL")));
        assertTrue("trade.yml wins for the same key", r.ordinary.pool.stream().filter(p -> p.key.equals("TORCH")).findFirst().get().max < 1);
        assertEquals(6 * 3_600_000L, r.ordinary.period());
        assertEquals(8 * 3_600_000L, r.special.period());
    }

    @Test
    public void ownGoodsPerPlayerRoundAndRefresh() {
        TradeRules r = bundled();
        List<TradeRules.Good> a = r.goods(r.ordinary, A, 3, 0);
        assertEquals(10, a.size());
        assertEquals(10, a.stream().map(g -> g.key).distinct().count());
        assertEquals(keys(a), keys(r.goods(r.ordinary, A, 3, 0)));
        assertNotEquals(keys(a), keys(r.goods(r.ordinary, B, 3, 0)));
        assertNotEquals("a refresh rolls a new set", keys(a), keys(r.goods(r.ordinary, A, 3, 1)));
        assertNotEquals(keys(a), keys(r.goods(r.ordinary, A, 4, 0)));
        for (TradeRules.Good g : a) {
            TradeRules.Pooled p = r.ordinary.pool.stream().filter(x -> x.key.equals(g.key)).findFirst().get();
            assertTrue(g.key + " " + g.price, g.price >= p.min * 0.85 - 1e-9 && g.price <= p.max * 1.15 + 1e-9);
            assertEquals(16384, g.amount);
        }
        assertEquals(5, r.goods(r.special, A, 3, 0).size());
    }

    @Test
    public void everyRefreshCostsMore() {
        TradeRules r = bundled();
        assertEquals(1, r.cost(1, 0));
        assertEquals(2, r.cost(1, 1));
        assertEquals(3, r.cost(1, 2));
        assertEquals(49, r.cost(49, 0));
        assertEquals(74, r.cost(49, 1));
        assertEquals(111, r.cost(49, 2));
        assertEquals(6, r.cost(4, 1));
        assertEquals(0, r.cost(0, 5));
    }

    @Test
    public void refreshesAreKeptAndCountFromTheRound() throws Exception {
        File f = new File(dir.getRoot(), "trade-refresh.log");
        TradeBook b = new TradeBook(f, t -> { });
        assertEquals(0, b.count(A, "ordinary", 5));
        Map<String, Long> sold = new HashMap<>();
        sold.put("COAL", 300L);
        b.done(b.paying(A, "ordinary", 5, 1, "pebbles", 11, 0, sold));
        b.done(b.paying(A, "ordinary", 5, 2, "amethysts", 0, 500, sold));
        assertEquals(2, b.count(A, "ordinary", 5));
        assertEquals(0, b.count(A, "special", 5));
        assertEquals(300, b.offset(A, "ordinary", 5, "COAL"));
        TradeBook again = new TradeBook(f, t -> { }); // no close: as after kill -9
        assertEquals(2, again.count(A, "ordinary", 5));
        assertEquals("a new round begins with nothing", 0, again.count(A, "ordinary", 6));
        assertEquals(0, again.offset(A, "ordinary", 6, "COAL"));
        assertTrue(again.move(A, B));
        assertEquals(2, new TradeBook(f, t -> { }).count(B, "ordinary", 5));
    }

    private static List<String> keys(List<TradeRules.Good> g) {
        List<String> out = new ArrayList<>();
        g.forEach(x -> out.add(x.key));
        return out;
    }

    @Test
    public void aCrashWhileARefreshIsPaid() throws Exception {
        File f = new File(dir.getRoot(), "trade-refresh.log");
        TradeBook b = new TradeBook(f, t -> { });
        Map<String, Long> sold = new HashMap<>();
        sold.put("COAL", 40L);
        // gizmos: the P line is written and the hold confirmed, then the server dies before the D line
        long gizmos = b.paying(A, "ordinary", 7, 1, "pebbles", 501, 0, sold);
        // amethysts: P line, then the server dies (taken or not)
        long amethysts = b.paying(B, "special", 3, 49, "amethysts", 0, 200, sold);
        assertEquals("nothing counts before it is settled", 0, b.count(A, "ordinary", 7));
        b.close();
        TradeBook again = new TradeBook(f, t -> { });
        assertEquals(2, again.pending().size());
        TradeBook.Pending pg = again.pending().get(0);
        TradeBook.Pending pa = again.pending().get(1);
        assertEquals(gizmos, pg.id);
        assertEquals(501, pg.hold);
        assertEquals(amethysts, pa.id);
        assertEquals(200, pa.before, 0);
        assertEquals("gizmos confirmed: the refresh counts", Trade.Settle.COUNT, Trade.settle(pg, true, Double.NaN));
        assertEquals("gizmos given back by Systematic: forgotten", Trade.Settle.FORGET, Trade.settle(pg, false, Double.NaN));
        assertEquals("amethysts taken without a refresh: back to him", Trade.Settle.REFUND, Trade.settle(pa, false, 151));
        assertEquals("amethysts not taken: forgotten", Trade.Settle.FORGET, Trade.settle(pa, false, 200));
        again.done(pg.id);
        again.drop(pa.id);
        assertEquals(1, again.count(A, "ordinary", 7));
        assertEquals(40, again.offset(A, "ordinary", 7, "COAL"));
        again.close();
        TradeBook third = new TradeBook(f, t -> { });
        assertTrue("settled once for good", third.pending().isEmpty());
        assertEquals(1, third.count(A, "ordinary", 7));
        assertEquals(0, third.count(B, "special", 3));
    }

    @Test
    public void volumeIsWorthTheCoinsAtHisBasePrice() {
        TradeRules r = bundled();
        assertEquals(10000, r.volumeCoins, 0);
        assertEquals(16, r.volumeLimit);
        TradeRules.Good cheap = new TradeRules.Good("COBBLESTONE", 0.25, 100, Collections.<String>emptyList());
        TradeRules.Good dear = new TradeRules.Good("DIAMOND", 41.0, 100, Collections.<String>emptyList());
        assertEquals("cheap goods: many pieces", 40000, r.volume(cheap));
        assertEquals("dear goods: few, rounded up", 244, r.volume(dear));
        r.coins = false;
        assertEquals("stacks mode", 12 * 64, r.volume(dear));
    }

    @Test
    public void boughtVolumeLastsUntilTheGoodsChangeAndTheLimitPerRound() throws Exception {
        File f = new File(dir.getRoot(), "trade-refresh.log");
        TradeBook b = new TradeBook(f, t -> { });
        long n = b.volume(A, "ordinary", 5, 0, "COAL", 4000, 31, 1, 5);
        assertEquals("pending counts against the limit at once", 1, b.spent(A, 5));
        assertEquals("but not as volume before it is paid", 0, b.extra(A, "ordinary", 5, 0, "COAL")[0]);
        b.done(n);
        b.done(b.volume(A, "ordinary", 5, 0, "COAL", 4000, 32, 1, 5));
        assertEquals(8000, b.extra(A, "ordinary", 5, 0, "COAL")[0]);
        assertEquals(2, b.spent(A, 5));
        assertEquals("a new round of the ordinary goods: the limit starts again", 0, b.spent(A, 6));
        b.done(b.paying(A, "ordinary", 5, 1, "pebbles", 33, 0, new HashMap<String, Long>()));
        assertEquals("after a paid refresh the goods are new: the volume is gone", 0, b.extra(A, "ordinary", 5, 1, "COAL")[0]);
        assertEquals("the limit is not reset by a refresh", 2, b.spent(A, 5));
        assertEquals("another round: gone", 0, b.extra(A, "ordinary", 6, 0, "COAL")[0]);
        // a crash after the gizmos were held and the V line written
        long open = b.volume(B, "special", 2, 0, "DIAMOND", 244, 40, 1, 5);
        b.close();
        TradeBook again = new TradeBook(f, t -> { });
        assertEquals(1, again.volumes().size());
        assertEquals(open, again.volumes().get(0).id);
        assertEquals(40, again.volumes().get(0).hold);
        assertEquals(2, again.spent(A, 5));
        again.drop(open); // Systematic gave the gizmos back
        assertEquals(0, again.spent(B, 5));
        again.done(again.volume(B, "special", 2, 0, "DIAMOND", 244, 41, 1, 5));
        again.close();
        TradeBook third = new TradeBook(f, t -> { });
        assertTrue(third.volumes().isEmpty());
        assertEquals(244, third.extra(B, "special", 2, 0, "DIAMOND")[0]);
        assertEquals(1, third.spent(B, 5));
        assertEquals("compaction drops volume of goods that have changed", 0, third.extra(A, "ordinary", 5, 0, "COAL")[0]);
    }
}
