package me.tearsmilk.buyerfy.multipliers;

import me.tearsmilk.buyerfy.multipliers.MultiplierRules.Category;
import me.tearsmilk.buyerfy.multipliers.MultiplierRules.Lot;
import me.tearsmilk.buyerfy.util.Upgrade;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MultipliersTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final List<String> said = new ArrayList<>();

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static MultiplierRules jar() {
        List<String> problems = new ArrayList<>();
        MultiplierRules r = MultiplierRules.read(yaml("multipliers.yml"), k -> true, problems);
        assertEquals("[]", problems.toString());
        return r;
    }

    private static MultiplierRules rules(String text, List<String> problems) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return MultiplierRules.read(y, k -> !k.equals("GONE"), problems);
    }

    private static UUID player(int i) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:P" + i).getBytes(StandardCharsets.UTF_8));
    }

    private MultiplierBook book() throws IOException {
        return new MultiplierBook(new File(tmp.getRoot(), "multipliers.log"), said::add);
    }

    // ---------------------------------------------------------------- categories

    @Test
    public void categoriesOfTheJar() {
        MultiplierRules r = jar();
        assertEquals("{all=0, blocks=105, plants=63, gems=33, hostile=39, peaceful=26, new=62, some=59, inedible=256}",
                r.categories.values().stream().map(c -> c.id + "=" + c.goods.size()).collect(Collectors.joining(", ", "{", "}")));
        assertEquals("all of them", "[plants, inedible]", r.of("wheat").toString());
        assertEquals("[blocks, plants, inedible]", r.of("PUMPKIN").toString());
        assertEquals("[hostile, inedible]", r.of("TIPPED_ARROW-POISON").toString());
        assertEquals("only for everything", "[]", r.of("BEDROCK").toString());
        assertEquals("every icon has its own place", 9, r.categories.values().stream().map(c -> c.slot).distinct().count());
    }

    /** Whatever a multiplier is for, somebody has to buy it. */
    @Test
    public void everythingCanBeSold() throws Exception {
        Set<String> sold = new HashSet<>();
        for (String file : new String[] {"items.yml", "season.yml", "trade.yml", "black.yml", "offers.yml"}) {
            Matcher m = Pattern.compile("(?m)^ +([A-Z][A-Z0-9_]*(?:-[A-Z_]+)?):").matcher(new String(Files.readAllBytes(new File("src/main/resources/" + file).toPath()), StandardCharsets.UTF_8));
            while (m.find()) {
                sold.add(m.group(1));
            }
        }
        List<String> must = Files.readAllLines(new File("src/test/resources/goods-of-the-buyer.txt").toPath());
        assertEquals(279, must.size());
        assertEquals("[]", must.stream().filter(k -> !sold.contains(k)).collect(Collectors.toList()).toString());
        for (Category c : jar().categories.values()) {
            assertEquals(c.id, "[]", c.goods.stream().filter(k -> !must.contains(k)).collect(Collectors.toList()).toString());
        }
    }

    // ---------------------------------------------------------------- the shop

    @Test
    public void prices() {
        MultiplierRules r = jar();
        assertEquals("32 32 128 48 0", r.price("random") + " " + r.price("day") + " " + r.price("week") + " " + r.price("mega") + " " + r.price("x"));
    }

    @Test
    public void chances() {
        MultiplierRules r = jar();
        Random random = new Random(5);
        Map<String, Integer> n = new HashMap<>();
        for (int i = 0; i < 20_000; i++) {
            Lot l = r.draw("random", random);
            n.merge(l.category, 1, Integer::sum);
            n.merge("level " + l.level, 1, Integer::sum);
            assertTrue(l.toString(), l.level == 1 ? l.stacks >= 60 && l.stacks <= 160 : l.level == 2 ? l.stacks >= 40 && l.stacks <= 100 : l.stacks >= 25 && l.stacks <= 60);
            Lot m = r.draw("mega", random);
            assertTrue(m.toString(), m.level == 3 ? m.stacks >= 20 && m.stacks <= 45 : m.level == 1 && m.stacks >= 250 && m.stacks <= 500);
        }
        assertEquals(11_000, n.get("level 1"), 400);
        assertEquals(2_400, n.get("level 3"), 250);
        assertEquals("rarer than the others", 20_000 * .4 / 8.4, n.get("all"), 150);
        assertEquals(20_000 / 8.4, n.get("gems"), 250);
    }

    @Test
    public void everybodyHasHisOwnOfferOfTheDay() {
        MultiplierRules r = jar();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            Lot day = r.offer("day", player(i), 20_000);
            assertEquals("a restart", day.toString(), jar().offer("day", player(i), 20_000).toString());
            assertEquals(day.category.equals("all") ? "1 x72" : "1 x108", day.level + " x" + day.stacks);
            Lot week = r.offer("week", player(i), 2900);
            assertEquals(week.category.equals("all") ? 360 : 540, week.stacks);
            seen.add(day.category);
        }
        assertEquals("all categories come", 9, seen.size());
        assertTrue("tomorrow another one", new HashSet<>(Arrays.asList(r.offer("day", A, 1).category, r.offer("day", A, 2).category, r.offer("day", A, 3).category, r.offer("day", A, 4).category)).size() > 1);
    }

    @Test
    public void mistakesInTheFile() throws Exception {
        List<String> problems = new ArrayList<>();
        MultiplierRules r = rules("week: {day: Funday}\ncategories:\n  all: {goods: [COAL]}\n  a: {goods: [\"COAL, GONE sand\", COAL]}\n  b: {icon: STONE}\n  C: {goods: [COAL]}\n"
                + "shop:\n  random: {price: 5, chances: [{weight: x, level: 1, stacks: 5}, {weight: 1, level: 4, stacks: 5}, {weight: 1, level: 2, stacks: 9-3}]}\n"
                + "  mega: {price: 5, chances: []}\n  day: {price: 7, categories: {zz: {stacks: 1}, a: {stacks: 3}}}\n  week: {price: -4}\n", problems);
        assertEquals(DayOfWeek.MONDAY, r.day);
        assertEquals("[all, a]", r.categories.keySet().toString());
        assertEquals("[COAL, SAND]", r.categories.get("a").goods.toString());
        assertEquals("5 0 7 0", r.price("random") + " " + r.price("mega") + " " + r.price("day") + " " + r.price("week"));
        Lot l = r.draw("random", new Random(1));
        assertTrue(l.level == 2 && l.stacks >= 3 && l.stacks <= 9);
        assertEquals(problems.toString(), 8, problems.size());
        assertFalse(rules("", new ArrayList<>()).enabled);
    }

    // ---------------------------------------------------------------- who has bought

    @Test
    public void oncePerDay() throws IOException {
        MultiplierBook b = book();
        b.buy(A, "day", 100, 7);
        b.settled(7, true);
        b.buy(A, "week", 14, 8);
        b.settled(8, true);
        for (int i = 0; i < 2; i++) {
            assertTrue(b.bought(A, "day", 100) && b.bought(A, "week", 14));
            assertFalse(b.bought(A, "day", 101) || b.bought(B, "day", 100) || b.bought(A, "week", 100));
            assertEquals("[]", b.pending().toString());
            b.close();
            b = book();
        }
        assertTrue(b.move(A, B));
        assertFalse(b.move(A, B));
        b = book();
        assertTrue(b.bought(B, "day", 100) && !b.bought(A, "day", 100));
        assertEquals("[]", said.toString());
    }

    @Test
    public void theServerDiesInAPurchase() throws IOException {
        MultiplierBook b = book();
        b.buy(A, "day", 99, 5);
        b.settled(5, true);
        b.buy(A, "day", 100, 7);
        b = book(); // no close
        assertEquals("[7]", b.pending().toString());
        assertTrue("it counts until it is known", b.bought(A, "day", 100));
        b = book();
        b.settled(7, false);
        assertFalse("not paid: he may buy it", b.bought(A, "day", 100));
        assertTrue("the older one is still known", b.bought(A, "day", 99));
        b.settled(7, true);
        assertFalse("settled once only", b.bought(A, "day", 100));
        b.buy(A, "day", 100, 9);
        b.move(A, B);
        b = book();
        b.settled(9, true);
        b = book();
        assertTrue(b.bought(B, "day", 100));
        assertEquals("[]", b.pending().toString());
        b.close();
        try {
            b.buy(A, "day", 200, 10);
            throw new AssertionError("closed");
        } catch (IOException e) {
            assertFalse("nothing has changed", b.bought(A, "day", 200));
        }
    }

    // ---------------------------------------------------------------- texts

    @Test
    public void bothLanguagesHaveEveryText() {
        YamlConfiguration ru = yaml("multipliers_ru_ru.yml");
        YamlConfiguration en = yaml("multipliers_en_en.yml");
        assertEquals(keys(ru), keys(en));
        for (String k : keys(ru)) {
            assertEquals(k, words(ru, k), words(en, k));
            assertFalse(k, String.valueOf(en.get(k)).matches("(?s).*[а-яА-ЯёЁ].*"));
            assertFalse("colours only from the palette: " + k, (String.valueOf(ru.get(k)) + en.get(k)).matches("(?s).*&[0-9a-f#].*"));
        }
        jar().categories.keySet().forEach(c -> assertTrue(c, ru.contains("categories." + c)));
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

    /** What an owner of the first version has: untouched it becomes the new one, his own changes stay. */
    @Test
    public void filesOfTheFirstVersion() throws Exception {
        for (String name : new String[] {"multipliers.yml", "multipliers_ru_ru.yml", "multipliers_en_en.yml"}) {
            String key = name.equals("multipliers.yml") ? "file-version" : "texts-version";
            String old = text("old/multipliers/1/" + name);
            File f = new File(tmp.getRoot(), name);
            Files.write(f.toPath(), old.getBytes(StandardCharsets.UTF_8));
            assertEquals(1, Upgrade.version(f, key));
            assertTrue(Upgrade.file(f, key, old, text(name), true, said) != null);
            assertEquals(text(name), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
        String old = text("old/multipliers/1/multipliers.yml");
        File f = new File(tmp.getRoot(), "own.yml");
        Files.write(f.toPath(), old.replace("price: 48", "price: 50").replace("    slot: 21\n    weight: 1", "    slot: 21\n    weight: 5").getBytes(StandardCharsets.UTF_8));
        Upgrade.file(f, "file-version", old, text("multipliers.yml"), true, said);
        MultiplierRules r = MultiplierRules.read(YamlConfiguration.loadConfiguration(f), k -> true, said);
        assertEquals(50, r.price("mega"));
        assertEquals(5, r.categories.get("peaceful").weight, 0);
        assertEquals(39, r.categories.get("hostile").goods.size());
        assertEquals("[]", said.toString());
    }

    private static String text(String name) throws IOException {
        return new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
    }
}
