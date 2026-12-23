package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.util.Problems;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LootTableTest {

    private static Map<String, Object> line(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            out.put((String) kv[i], kv[i + 1]);
        }
        return out;
    }

    @SafeVarargs
    private static LootTable table(Problems p, String id, Map<String, Object>... lines) {
        return LootTable.read(id, id, Arrays.asList(lines), id, p);
    }

    @Test
    public void rollsFollowWeightsChancesAndAmounts() {
        Problems p = new Problems("ru_ru");
        LootTable t = table(p, "a", line("item", "STONE", "amount", "2-5", "weight", 30),
                line("money", "10-20.5", "weight", 10), line("command", "say hi", "weight", 60, "chance", 25));
        assertTrue(p.list().toString(), p.list().isEmpty());
        Random r = new Random(3);
        Map<String, Integer> seen = new HashMap<>();
        int n = 100000;
        for (int i = 0; i < n; i++) {
            LootTable.Prize z = t.roll(r, x -> null);
            if (z == null) {
                seen.merge("none", 1, Integer::sum);
            } else if (z.entry.item != null) {
                assertTrue(z.amount >= 2 && z.amount <= 5 && z.amount == Math.rint(z.amount));
                seen.merge("item" + (int) z.amount, 1, Integer::sum);
            } else if (z.entry.money != null) {
                assertTrue(z.amount >= 10 && z.amount <= 20.5);
                assertEquals("whole cents", Math.rint(z.amount * 100), z.amount * 100, 1e-6);
                seen.merge("money", 1, Integer::sum);
            } else {
                assertEquals(1, z.amount, 0);
                seen.merge("command", 1, Integer::sum);
            }
        }
        assertEquals(0.45, seen.get("none") / (double) n, 0.01);
        assertEquals(0.10, seen.get("money") / (double) n, 0.01);
        assertEquals(0.15, seen.get("command") / (double) n, 0.01);
        for (int k = 2; k <= 5; k++) {
            assertEquals(0.075, seen.get("item" + k) / (double) n, 0.01);
        }
        assertEquals(0.15, t.share(t.entries.get(2)), 1e-9);
    }

    @Test
    public void listsInsideLists() {
        Problems p = new Problems("ru_ru");
        Map<String, LootTable> all = new HashMap<>();
        all.put("in", table(p, "in", line("item", "DIRT", "weight", 1), line("item", "SAND", "weight", 3)));
        all.put("out", table(p, "out", line("table", "IN", "weight", 1), line("item", "STONE", "weight", 1)));
        all.put("loop", table(p, "loop", line("table", "loop", "weight", 1)));
        assertTrue(p.list().isEmpty());
        Map<LootTable.Entry, Double> shares = all.get("out").all(all::get);
        List<Double> parts = new ArrayList<>(shares.values());
        assertEquals(Arrays.asList(0.125, 0.375, 0.5), parts);
        assertNull("a list that names itself ends", all.get("loop").roll(new Random(1), all::get));
        assertTrue(all.get("loop").all(all::get).isEmpty());
    }

    @Test
    public void mistakesAreNamed() {
        Problems p = new Problems("ru_ru");
        table(p, "bad", line("item", "STONE", "money", 5), line("item", "STONE", "amount", "5-2"), line("item", "STONE", "wieght", 5));
        String all = String.join("\n", p.list());
        assertEquals(all, 3, p.list().size());
        assertTrue(all, all.contains("line 1") && all.contains("exactly one"));
        assertTrue(all, all.contains("line 2") && all.contains("5-2"));
        assertTrue(all, all.contains("did you mean 'weight'"));
    }
}
