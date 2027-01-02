package me.tearsmilk.buyerfy.black;

import me.tearsmilk.buyerfy.black.BlackRules.Category;
import me.tearsmilk.buyerfy.black.BlackRules.Good;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BlackTest {

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static BlackRules jar() {
        List<String> problems = new ArrayList<>();
        BlackRules r = BlackRules.read(yaml("black.yml"), k -> true, problems);
        assertEquals("[]", problems.toString());
        return r;
    }

    private static BlackRules rules(String text, List<String> problems) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return BlackRules.read(y, k -> !k.equals("GONE"), problems);
    }

    private static UUID player(int i) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:P" + i).getBytes(StandardCharsets.UTF_8));
    }

    private static String text(List<Good> goods) {
        return goods.stream().map(g -> g.key + g.base).collect(Collectors.joining(" "));
    }

    @Test
    public void everybodyHasHisOwnGoods() {
        BlackRules r = jar();
        assertEquals("[plants, mobs, blocks, gems]", r.categories.stream().map(c -> c.id).collect(Collectors.toList()).toString());
        for (Category c : r.categories) {
            Set<String> all = new HashSet<>();
            for (int i = 0; i < 300; i++) {
                List<Good> goods = r.goods(player(i), 4, c);
                assertEquals(14, goods.stream().map(g -> g.key).distinct().count());
                assertEquals("a restart", text(goods), text(jar().goods(player(i), 4, c)));
                all.add(text(goods));
                for (BlackRules.Group g : c.groups) {
                    assertEquals("as many of each group as everybody", g.count, goods.stream().filter(x -> g.goods.containsKey(x.key)).count());
                }
                for (Good g : goods) {
                    double middle = c.groups.stream().filter(x -> x.goods.containsKey(g.key)).findFirst().get().goods.get(g.key);
                    assertTrue(g.key, Math.abs(g.base - middle) <= middle * 0.15 + 1e-6);
                    assertEquals("found by its name", g.base, r.good(player(i), 4, g.key).base, 0);
                }
            }
            assertEquals("nobody has the same", 300, all.size());
            assertNotEquals("the next week", text(r.goods(player(1), 4, c)), text(r.goods(player(1), 5, c)));
        }
        assertNull(r.good(player(1), 4, "BEDROCK"));
        assertEquals("round and round", "gems", r.category(-1).id);
        assertEquals("plants", r.category(4).id);
    }

    @Test
    public void theMoreHeEarnsTheLessHeGets() {
        BlackRules r = jar(); // half the price after 40 stacks, never below 35%
        Good g = new Good("WHEAT", 100);
        assertEquals("almost the full price: it falls from the first piece on", 98, r.sum(g, 0, 64, 1), 0);
        assertEquals(1, r.part(g, 0), 0);
        assertEquals(0.5, r.part(g, 4000), 1e-9);
        assertEquals(0.35, r.part(g, 1e9), 1e-9);
        assertEquals(35, r.sum(g, 1e9, 64, 1), 0);
        assertEquals("a multiplier counts for the lowest price too", 70, r.sum(g, 1e9, 64, 2), 0);
        assertEquals("one is worth more than a coin", 1, r.sum(g, 0, 1, 1), 0);
        assertEquals("and here less than one", 0, r.sum(new Good("DIRT", 10), 0, 6, 1), 0);
        double last = 1e9;
        double earned = 0;
        for (int i = 0; i < 300; i++) {
            double sum = r.sum(g, earned, 64, 1);
            assertTrue(sum + " after " + last, sum <= last && sum >= 35);
            last = sum;
            earned += sum;
        }
        assertEquals(35, last, 0);
        assertEquals("it does not matter how he divides it, but for the parts of a coin", r.sum(g, 0, 64 * 300, 1), earned, 300);
    }

    /** Counted piece by piece, a very small step each time. */
    @Test
    public void theFormulaIsRight() throws Exception {
        Random random = new Random(3);
        for (int i = 0; i < 40; i++) {
            BlackRules r = rules("half: " + (i % 5 == 0 ? 0 : 1 + random.nextInt(30)) + "\nfloor: " + random.nextInt(100), new ArrayList<>());
            Good g = new Good("X", 1000 + random.nextInt(9000));
            double start = random.nextInt(3) * random.nextInt(50_000);
            int n = 1 + random.nextInt(3000);
            double m = 1 + random.nextInt(3) / 2D;
            double earned = start;
            for (int k = 0; k < n * 20; k++) {
                earned += g.base / 64 * m / 20 * r.part(g, earned);
            }
            assertEquals("round " + i, earned - start, r.sum(g, start, n, m), (earned - start) * 0.002 + 1.5);
        }
    }

    @Test
    public void mistakesInTheFile() throws Exception {
        List<String> problems = new ArrayList<>();
        BlackRules r = rules("day: Funday\ntime: 7\nspread: x\nfloor: 200\ncategories:\n  a: {groups: {one: {count: 9, goods: {COAL: 5, STONE: 0, DIRT: x, GONE: 5, SAND: 6, TIPPED_ARROW-SLOWNESS: 7}}}}\n"
                + "  b: {icon: STONE}\n  c: {groups: {two: {count: 1, goods: {COAL: 9, CLAY: 9}}}}\n", problems);
        assertEquals(DayOfWeek.MONDAY, r.day);
        assertEquals(LocalTime.MIDNIGHT, r.time);
        assertEquals(15, r.spread, 0);
        assertEquals(0.35, r.floor, 0);
        assertEquals("[COAL, SAND, TIPPED_ARROW-SLOWNESS]", r.goods(player(1), 1, r.category(0)).stream().map(g -> g.key).sorted().collect(Collectors.toList()).toString());
        assertEquals("only once in the whole file", "[CLAY]", r.goods(player(1), 1, r.category(1)).stream().map(g -> g.key).collect(Collectors.toList()).toString());
        assertEquals(problems.toString(), 9, problems.size());
        assertFalse("nothing to sell", rules("", new ArrayList<>()).enabled);
        assertEquals(LocalTime.of(18, 30), rules("time: \"18:30\"", new ArrayList<>()).time);
    }

    @Test
    public void bothLanguagesHaveEveryText() {
        YamlConfiguration ru = yaml("black_ru_ru.yml");
        YamlConfiguration en = yaml("black_en_en.yml");
        assertEquals(keys(ru), keys(en));
        for (String k : keys(ru)) {
            assertEquals(k, words(ru, k), words(en, k));
            assertFalse(k, String.valueOf(en.get(k)).matches("(?s).*[а-яА-ЯёЁ].*"));
            assertFalse("colours only from the palette: " + k, (String.valueOf(ru.get(k)) + en.get(k)).matches("(?s).*&[0-9a-f#].*"));
        }
        for (String language : new String[] {"ru_ru", "en_en"}) {
            YamlConfiguration own = yaml("black_" + language + ".yml");
            YamlConfiguration all = yaml("messages_" + language + ".yml");
            for (Category c : jar().categories) {
                assertTrue(c.id, own.contains("categories." + c.id));
                c.groups.forEach(g -> g.goods.keySet().forEach(k -> assertTrue(k, own.contains("items." + k) || all.contains("items." + k))));
            }
        }
        assertEquals("places for all", 14, yaml("black.yml").getIntegerList("menu.goods").size());
    }

    private static Set<String> keys(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !(y.get(k) instanceof ConfigurationSection)).collect(Collectors.toSet());
    }

    private static List<String> words(YamlConfiguration y, String key) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\{[a-z-]+}").matcher(String.valueOf(y.get(key)));
        while (m.find()) {
            out.add(m.group());
        }
        Collections.sort(out);
        return out;
    }
}
