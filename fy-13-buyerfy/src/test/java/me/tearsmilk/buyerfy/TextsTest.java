package me.tearsmilk.buyerfy;

import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.sell.Catalog;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The files of the jar fit together. */
public class TextsTest {

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    private static Set<String> keys(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !(y.get(k) instanceof ConfigurationSection)).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> words(Object text) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("\\{[a-z-]+}").matcher(String.valueOf(text));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    @Test
    public void bothLanguagesHaveTheSame() {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration en = yaml("messages_en_en.yml");
        assertEquals(keys(ru), keys(en));
        for (String k : keys(ru)) {
            assertEquals(k, words(ru.get(k)), words(en.get(k)));
            assertTrue(k, !String.valueOf(en.get(k)).matches("(?s).*[а-яА-Я].*"));
            assertTrue(k, !String.valueOf(ru.get(k)).contains("&8") && !String.valueOf(ru.get(k)).contains("&0"));
        }
    }

    @Test
    public void everyTextOfTheCodeExists() throws IOException {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        List<String> bad = new ArrayList<>();
        int n = 0;
        try (Stream<Path> all = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : all.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                String code = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("\"((?:general|sell|season|ask|npc|top|history|help|admin|gui|export|time)\\.[a-z][a-z.-]*[a-z])\"").matcher(code);
                while (m.find()) {
                    n++;
                    if (!ru.contains(m.group(1)) && !m.group(1).endsWith(".yml") && !yaml("config.yml").contains(m.group(1)) && !m.group(1).startsWith("season.")) {
                        bad.add(p.getFileName() + ": " + m.group(1));
                    }
                }
                Matcher b = Pattern.compile("(?:button|item)\\((?:[\\w.(), ]+, )?p, \"([a-z]+)\", \"([a-z-]+)\"").matcher(code);
                while (b.find()) {
                    n++;
                    if (!ru.contains("gui." + b.group(1) + "." + b.group(2) + ".name") && !ru.contains("gui.common." + b.group(2) + ".name")) {
                        bad.add(p.getFileName() + ": button " + b.group(1) + "." + b.group(2));
                    }
                }
            }
        }
        for (me.tearsmilk.buyerfy.core.Deal.No no : me.tearsmilk.buyerfy.core.Deal.No.values()) {
            String key = "sell." + no.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
            if (!ru.contains(key)) {
                bad.add(key);
            }
        }
        assertTrue("found " + n, n > 90);
        assertEquals(Collections.emptyList(), bad);
    }

    /** Only names of the palette and formats like bold: the owner changes the colours in one place. */
    @Test
    public void allColoursComeFromThePalette() {
        Set<String> names = yaml("config.yml").getConfigurationSection("style.palette").getKeys(false);
        for (String f : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            YamlConfiguration y = yaml(f);
            for (String k : keys(y)) {
                String text = String.valueOf(y.get(k));
                assertTrue(f + " " + k + ": " + text, !text.matches("(?s).*&(?:[0-9a-f](?![a-z ])|#).*") && !text.matches("(?s).*gradient:#.*"));
                Matcher m = Pattern.compile("\\{#([^}]*)}").matcher(text);
                while (m.find()) {
                    assertTrue(f + " " + k + " " + m.group(), names.contains(m.group(1)));
                }
            }
        }
    }

    @Test
    public void theBundledListIsGood() {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        Catalog c = new Catalog(yaml("config.yml"), yaml("items.yml"), yaml("season.yml"), k -> null);
        assertEquals(Collections.emptyList(), c.problems);
        assertTrue(c.goods.size() + " goods on 1.16.5", c.goods.size() >= 80);
        assertEquals(8, c.categories.size());
        assertTrue("enough not to repeat", c.season.size() >= 2 * c.rules.seasonCount);
        List<String> bad = new ArrayList<>();
        for (Goods g : c.goods) {
            if (!ru.contains("items." + g.key) || !ru.contains("categories." + g.category)) {
                bad.add(g.key);
            }
        }
        for (Goods g : c.season) {
            if (!ru.contains("items." + g.key)) {
                bad.add("season " + g.key);
            }
            assertTrue(g.key + " has a limit", g.limit > 0);
        }
        assertEquals(Collections.emptyList(), bad);
        ru.getConfigurationSection("items").getKeys(false).forEach(k -> assertTrue(k, yaml("items.yml").contains("items." + k) || yaml("season.yml").contains("items." + k)));
    }

    @Test
    public void mistakesInTheFilesAreSaidAndDoNotStopTheRest() throws Exception {
        YamlConfiguration items = new YamlConfiguration();
        items.loadFromString("items:\n  COAL: 2\n  STONE: {price: '1,5 - 0.5'}\n  DIRT: {price: -3}\n  SAND: {price: nothing}\n  a.b: 1\n  gem: {item: 'saved:gone', price: 5}\n"
                + "  FUTURE_THING: 5\n  GRAVEL: {price: 1, limit: many}\n");
        YamlConfiguration season = new YamlConfiguration();
        season.loadFromString("day: funday\ntime: 18:30\nzone: Moon/Crater\ncount: 0\nitems: {ICE: {price: 1}}");
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("rotation: {minutes: -5}\ndemand: {floor: 200}\nmultipliers: {vip: x}");
        Catalog c = new Catalog(config, items, season, k -> null);
        assertEquals("[COAL, STONE, GRAVEL]", c.goods.stream().map(g -> g.key).collect(Collectors.toList()).toString());
        assertEquals(0.5, c.goods.get(1).min, 0);
        assertEquals(1, c.unknown);
        assertEquals(60, c.rules.rotationMinutes);
        assertEquals(60, c.rules.demandFloor, 0);
        assertEquals("18:30", c.rules.week.time.toString());
        assertEquals(java.time.DayOfWeek.MONDAY, c.rules.week.day);
        assertEquals(7, c.rules.seasonCount);
        assertEquals(c.problems.toString(), 11, c.problems.size());
    }

    @Test
    public void prices() {
        for (String bad : new String[] {"NaN", "-5", "0", "", "1e9", "Infinity", "5-", "a", "null", "1-2-3"}) {
            assertNull(bad, Catalog.price(bad));
        }
        assertEquals(2, Catalog.price("5-2")[0], 0);
        assertEquals(5, Catalog.price("2 - 5")[1], 0);
    }
}
