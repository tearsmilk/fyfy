package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.util.Messages;
import me.tearsmilk.auctionfy.util.Palette;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The files in the jar, of all parts. */
public class TextsTest {

    private static final String[] PARTS = {"messages", "market", "bids", "commands"};
    private static final Pattern WORD = Pattern.compile("\\{([a-z-]+)[|}]");

    private static YamlConfiguration yaml(String name) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Files.readString(new File("src/main/resources/" + name).toPath()));
        return y;
    }

    private static List<String> texts(YamlConfiguration y, String key) {
        return y.isList(key) ? y.getStringList(key) : List.of(String.valueOf(y.get(key)));
    }

    private static List<String> leaves(YamlConfiguration y) {
        return y.getKeys(true).stream().filter(k -> !y.isConfigurationSection(k)).toList();
    }

    private static Set<String> words(List<String> texts) {
        Set<String> out = new TreeSet<>();
        Matcher m = WORD.matcher(String.join("\n", texts));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    @Test
    public void bothLanguagesSayTheSameThings() throws Exception {
        Set<String> all = new HashSet<>();
        for (String part : PARTS) {
            YamlConfiguration ru = yaml(part + "_ru_ru.yml");
            YamlConfiguration en = yaml(part + "_en_en.yml");
            assertEquals(part, ru.getKeys(true).toString(), en.getKeys(true).toString());
            for (String key : leaves(ru)) {
                assertFalse("on and off are no names in YAML: " + key, key.matches("(.*\\.)?(true|false)"));
                assertTrue("two parts have " + key, key.equals("texts-version") || all.add(key));
                assertEquals("words of " + key, words(texts(ru, key)), words(texts(en, key)));
                for (String t : texts(en, key)) {
                    assertFalse(key + ": " + t, t.matches("(?s).*[А-Яа-яЁё].*"));
                }
            }
        }
    }

    @Test
    public void onlyColoursThatExist() throws Exception {
        List<String> problems = new ArrayList<>();
        Palette.load(null, yaml("config.yml").getConfigurationSection("style.palette"), problems);
        assertEquals("[]", problems.toString());
        for (String part : PARTS) {
            for (String language : new String[] {"_ru_ru.yml", "_en_en.yml"}) {
                YamlConfiguration y = yaml(part + language);
                for (String key : leaves(y)) {
                    for (String t : texts(y, key)) {
                        assertFalse(part + language + " " + key + ": " + t, Palette.apply(t).contains("{#") || t.contains("&8"));
                    }
                }
            }
        }
    }

    /** Long lines make a tooltip that covers the menu. */
    @Test
    public void descriptionsAreNarrow() throws Exception {
        Palette.load(null, yaml("config.yml").getConfigurationSection("style.palette"), new ArrayList<>());
        String[] big = {"price", "1 000 000 000⛃", "sum", "1 000 000 000⛃", "unit", "1 000 000 000⛃", "start", "50 000 000⛃", "step", "5 000 000⛃", "now", "1 000 000 000⛃", "player", "SixteenLetters16", "seller",
            "SixteenLetters16", "left", "23 ч 59 мин", "n", "64", "max", "25", "list", "", "page", "12", "pages", "12", "tax", "10"};
        for (String part : PARTS) {
            for (String language : new String[] {"_ru_ru.yml", "_en_en.yml"}) {
                YamlConfiguration y = yaml(part + language);
                for (String key : leaves(y)) {
                    if (key.startsWith("gui.") && !key.endsWith("title")) {
                        for (String t : texts(y, key)) {
                            String seen = Messages.format(null, t, big).replaceAll("\u00a7.", "");
                            assertTrue(part + language + " " + key + ", " + seen.length() + ": " + seen, seen.length() <= 46);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void whatTheOwnerAskedFor() throws Exception {
        YamlConfiguration c = yaml("config.yml");
        assertEquals("4 6 7 8 10 12 15 18 25", c.getInt("limits.default") + " " + String.join(" ", List.of("chaos", "aura", "holly", "crystal", "wizard", "demon", "succub", "hype").stream()
                .map(g -> String.valueOf(c.getInt("limits.groups." + g))).toList()));
        assertEquals("12 24 24 48 30 3 0", c.getInt("market.hours") + " " + c.getInt("market.long-hours") + " " + c.getInt("keep.hours") + " " + c.getInt("keep.long-hours") + " " + c.getInt("pebbles.minutes") + " "
                + c.getInt("pebbles.keep-hours") + " " + c.getInt("tax"));
        assertEquals("50000000 5000000 1000000000 50000000", c.getLong("bids.max-start") + " " + c.getLong("bids.max-step") + " " + c.getLong("bids.most") + " " + c.getLong("auto.max"));
        Set<String> categories = yaml("categories.yml").getConfigurationSection("categories").getKeys(false);
        assertEquals("18 and all of them", 18, categories.size());
        Set<String> names = new java.util.LinkedHashSet<>(yaml("messages_ru_ru.yml").getConfigurationSection("categories").getKeys(false));
        assertTrue(names.remove("all"));
        assertEquals(names.toString(), categories.toString());
    }

    @Test
    public void times() {
        assertEquals(5 * 3600, Selling.seconds("5"));
        assertEquals(5 * 3600, Selling.seconds("5h"));
        assertEquals(5 * 3600, Selling.seconds("5Ч"));
        assertEquals(1800, Selling.seconds("30m"));
        assertEquals(1800, Selling.seconds("30мин"));
        assertEquals(86400, Selling.seconds("1d"));
        for (String no : new String[] {"", "0", "-5", "h", "5x", "5.5", "999999"}) {
            assertEquals(no, -1, Selling.seconds(no));
        }
    }

    @Test
    public void termsOfALot() {
        long h = 3600;
        long most = 1_000_000_000;
        assertEquals("nothing said: 12 hours, also for those who may take 24", new Selling.Terms(50, 5, 12 * h, true, 48 * h), Selling.terms(false, 0, 12 * h, h, 24 * h, 48 * h, 50, 5, most));
        assertTrue(Selling.terms(false, 24 * h, 12 * h, h, 24 * h, 48 * h, 50, 5, most).timeFits());
        assertFalse(Selling.terms(false, 24 * h, 12 * h, h, 12 * h, 24 * h, 50, 5, most).timeFits());
        assertFalse(Selling.terms(false, h - 1, 12 * h, h, 12 * h, 24 * h, 50, 5, most).timeFits());
        for (long wanted : new long[] {0, 60, 5 * h, 99 * h}) {
            assertEquals("a title", new Selling.Terms(most, most, 24 * h, true, 0), Selling.terms(true, wanted, 12 * h, h, 12 * h, 24 * h, 50, 5, most));
        }
    }

    /** Everything Desk can say has a line. */
    @Test
    public void nothingIsMissing() throws Exception {
        YamlConfiguration y = yaml("messages_ru_ru.yml");
        String desk = Files.readString(new File("src/main/java/me/tearsmilk/auctionfy/core/Desk.java").toPath());
        Matcher m = Pattern.compile("voice\\.say\\(who, ([^;]*?), (?:null|l|a\\.value\\(\\)(?:\\.lot\\(\\))?), ").matcher(desk);
        int n = 0;
        while (m.find()) {
            Matcher word = Pattern.compile("\"([a-z-]+)\"").matcher(m.group(1));
            while (word.find()) {
                n++;
                assertTrue(word.group(1), y.isString("say." + word.group(1)));
            }
        }
        assertTrue(String.valueOf(n), n > 25);
        for (String k : new String[] {"gone", "own", "only-whole", "too-much", "changed"}) {
            assertTrue(k, y.isString("say." + k));
        }
        for (String k : new String[] {"sold", "outbid", "won", "expired", "more"}) {
            assertTrue(k, y.isString("news." + k));
        }
    }
}
