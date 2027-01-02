package me.tearsmilk.buyerfy.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class SeasonPickTest {

    static Goods goods(String key, String group, double weight, boolean must) {
        return new Goods(key, "STONE", Goods.Match.PLAIN, 10, 10, group, 100, -1, "", weight, must, 0, 64, "");
    }

    private static List<Goods> pool(int n) {
        List<Goods> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(goods("G" + i, "group" + i % 6, 10, false));
        }
        return out;
    }

    private static List<String> keys(List<Goods> list) {
        return list.stream().map(g -> g.key).collect(Collectors.toList());
    }

    @Test
    public void onlyTheWeekDecides() {
        Rules r = new Rules();
        List<Goods> a = pool(30);
        List<Goods> b = pool(30);
        Collections.shuffle(b);
        Set<String> all = new HashSet<>();
        for (long week = 2950; week < 3050; week++) {
            List<String> one = keys(new SeasonPick(a, r).week(week));
            assertEquals("the order of the file does not matter", one, keys(new SeasonPick(b, r).week(week)));
            assertEquals(7, one.size());
            assertEquals(7, new HashSet<>(one).size());
            all.addAll(one);
        }
        assertEquals("everything has its turn", 30, all.size());
        List<String> before = keys(new SeasonPick(a, r).week(2950));
        r.seed = "another";
        assertNotEquals(before, keys(new SeasonPick(a, r).week(2950)));
    }

    @Test
    public void neverTwiceInARow() {
        Rules r = new Rules();
        SeasonPick pick = new SeasonPick(pool(30), r);
        Set<String> last = new HashSet<>();
        for (long week = 2900; week < 3100; week++) {
            Set<String> now = new HashSet<>(keys(pick.week(week)));
            Set<String> both = new HashSet<>(now);
            both.retainAll(last);
            assertTrue("week " + week + " again: " + both, both.isEmpty());
            last = now;
        }
        r.noRepeat = false;
        boolean again = false;
        for (long week = 2900; week < 2950; week++) {
            Set<String> both = new HashSet<>(keys(pick.week(week)));
            both.retainAll(keys(pick.week(week + 1)));
            again |= !both.isEmpty();
        }
        assertTrue("without the rule it does happen", again);
    }

    @Test
    public void mixAndMust() {
        Rules r = new Rules();
        r.perGroup = 2;
        r.groups.put("rare", 1);
        List<Goods> pool = pool(30);
        pool.add(goods("STAR", "stars", 10, true));
        pool.add(goods("GEM", "rare", 0.001, false));
        pool.add(goods("GEM2", "rare", 0.001, false));
        pool.add(goods("GEM3", "rare", 0.001, false)); // with two of them "never twice in a row" could leave none
        pool.add(goods("NEVER", "none", 0, false));
        for (long week = 2900; week < 2990; week++) {
            List<Goods> now = new SeasonPick(pool, r).week(week);
            assertEquals(7, now.size());
            assertTrue(keys(now).contains("STAR"));
            assertTrue(keys(now).stream().anyMatch(k -> k.startsWith("GEM")));
            assertTrue(!keys(now).contains("NEVER"));
            now.stream().collect(Collectors.groupingBy(g -> g.category, Collectors.counting())).forEach((g, n) -> assertTrue(g + " " + n, n <= 2));
        }
    }

    @Test
    public void aSmallPoolIsUsedUp() {
        Rules r = new Rules();
        assertEquals(7, new SeasonPick(pool(8), r).week(2950).size());
        assertEquals(3, new SeasonPick(pool(3), r).week(2950).size());
        assertEquals(0, new SeasonPick(pool(0), r).week(2950).size());
    }
}
