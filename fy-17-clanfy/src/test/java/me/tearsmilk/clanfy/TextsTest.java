package me.tearsmilk.clanfy;

import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Clans;
import me.tearsmilk.clanfy.core.Rules;
import me.tearsmilk.clanfy.util.Colors;
import me.tearsmilk.clanfy.util.Messages;
import me.tearsmilk.clanfy.util.Palette;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The files in the jar. */
public class TextsTest {

    private static final String[] LANGUAGES = {"messages_ru_ru.yml", "messages_en_en.yml"};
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

    @Test
    public void bothLanguagesSayTheSameThings() throws Exception {
        YamlConfiguration ru = yaml(LANGUAGES[0]);
        YamlConfiguration en = yaml(LANGUAGES[1]);
        assertEquals(ru.getKeys(true).toString(), en.getKeys(true).toString());
        for (String key : leaves(ru)) {
            assertFalse("on and off are no names in YAML: " + key, key.matches("(.*\\.)?(true|false)"));
            assertEquals("words of " + key, words(texts(ru, key)), words(texts(en, key)));
            assertEquals("lines of " + key, texts(ru, key).size(), texts(en, key).size());
            for (String t : texts(en, key)) {
                assertFalse(key + ": " + t, t.matches("(?s).*[А-Яа-яЁё].*"));
            }
        }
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
    public void everyAnswerHasAText() throws Exception {
        for (String file : LANGUAGES) {
            YamlConfiguration y = yaml(file);
            for (Clans.Answer a : Clans.Answer.values()) {
                assertTrue(file + " " + a.key(), a == Clans.Answer.DONE || y.isString(a.key()));
            }
        }
    }

    @Test
    public void onlyColoursThatExist() throws Exception {
        List<String> problems = new ArrayList<>();
        Palette.load(null, yaml("config.yml").getConfigurationSection("style.palette"), problems);
        assertEquals("[]", problems.toString());
        for (String file : LANGUAGES) {
            YamlConfiguration y = yaml(file);
            for (String key : leaves(y)) {
                for (String t : texts(y, key)) {
                    assertFalse(file + " " + key + ": " + t, Palette.apply(t).contains("{#"));
                }
            }
        }
    }

    /** Long lines make a tooltip that covers the menu. */
    @Test
    public void descriptionsAreNarrow() throws Exception {
        Palette.load(null, yaml("config.yml").getConfigurationSection("style.palette"), new ArrayList<>());
        String[] big = {"clan", "ЖЖЖЖЖЖЖЖЖЖЖЖ", "level", "20", "next", "20", "leader", "SixteenLetters16", "points", "12 345", "count", "22", "members", "21", "places", "21", "price", "1 000 000⛃",
                "treasury", "125 000 000⛃", "balance", "125 000 000⛃", "sum", "1 000 000⛃", "color", "Тёмно-синий", "need-points", "19", "need-coins", "1 000 000⛃", "points-ok", "x", "coins-ok", "x",
                "n", "3", "world", "world_the_nether", "x", "-29999999", "y", "-64", "z", "-29999999", "time", "14 часов", "player", "SixteenLetters16", "online", "не в игре", "names", "", "modes", "", "action", "", "actions", "", "role", "Заместитель"};
        for (String file : LANGUAGES) {
            YamlConfiguration y = yaml(file);
            for (String key : leaves(y)) {
                if (key.startsWith("gui.") && !key.endsWith("title") && !key.startsWith("gui.lines.") && !key.startsWith("gui.members.member.")) { // the owner has given those
                    for (String t : texts(y, key)) {
                        for (String line : Messages.format(null, t, big).split("\n")) {
                            String seen = line.replaceAll("\u00a7.", "");
                            assertTrue(file + " " + key + ", " + seen.length() + ": " + seen, seen.length() <= 38);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void buttonsHaveTexts() throws Exception {
        YamlConfiguration menus = yaml("menus.yml");
        for (String file : LANGUAGES) {
            YamlConfiguration y = yaml(file);
            for (String menu : List.of("start", "list", "main", "upgrade", "armor", "members", "treasury", "spots", "confirm")) {
                assertTrue(menu, y.isString("gui." + menu + ".title"));
                for (String button : menus.getConfigurationSection(menu).getKeys(false)) {
                    assertTrue(file + " " + menu + " " + button, button.equals("sums") || button.equals("line") || y.isString("gui." + menu + "." + button + ".name") || y.isString("gui.common." + button + ".name"));
                }
            }
        }
    }

    @Test
    public void theSettingsAreWhatTheOwnerAskedFor() throws Exception {
        YamlConfiguration c = yaml("config.yml");
        List<String> problems = new ArrayList<>();
        Rules r = ClanFyPlugin.rules(c, problems);
        Set<String> colors = ClanFyPlugin.colors(c, problems).keySet();
        assertEquals("[]", problems.toString());
        assertEquals(21, colors.size());
        assertEquals(21, new TreeSet<>(ClanFyPlugin.colors(c, problems).values()).size());
        for (String file : LANGUAGES) {
            ConfigurationSection names = yaml(file).getConfigurationSection("colors");
            assertEquals(colors.toString(), names.getKeys(false).toString());
        }
        YamlConfiguration menus = yaml("menus.yml");
        assertEquals(21, new TreeSet<>(menus.getIntegerList("armor.color.slots")).size());
        assertEquals(r.slots() + r.extraSlots(), new TreeSet<>(menus.getIntegerList("members.member.slots")).size());
        assertEquals("[1000, 10000, 100000, 1000000]", menus.getLongList("treasury.sums").toString());
        assertEquals(5_000_000, r.price());
        assertEquals(new Rules.Need(1, 100_000), r.next(1));
        assertEquals(15_000, r.point(1));
        assertEquals(7, r.slots());
        assertEquals(14, r.extraSlots());
        assertEquals(1_000_000, r.slotPrice());
        assertEquals(2, r.deputies());
        assertEquals("[INVITE, KICK, POINTS, SPEND, PVP]", new TreeSet<>(r.rights().get(Clan.Role.DEPUTY)).toString());
        assertEquals("[]", r.rights().get(Clan.Role.MEMBER).toString());
        assertEquals(Rules.Right.values().length, c.getConfigurationSection("roles.deputy").getKeys(false).size());
        assertEquals("[0.0, 6.0, 14.0]", r.spotHours().toString());
        for (int n = 1; r.next(n + 1) != null; n++) {
            assertTrue("every level costs more", r.next(n + 1).points() > r.next(n).points() && r.next(n + 1).coins() > r.next(n).coins() && r.point(n + 1) > r.point(n));
        }
    }

    @Test
    public void mistakesInTheSettingsAreReported() throws Exception {
        YamlConfiguration c = new YamlConfiguration();
        c.loadFromString("levels:\n  2: {points: 1, coins: 5}\n  4: {points: 1, coins: 5}\narmor:\n  colors: {a: red}\nroles:\n  deputy: {fly: true, spend: true}");
        List<String> problems = new ArrayList<>();
        assertEquals(1, ClanFyPlugin.rules(c, problems).levels().size());
        assertEquals("one colour is always there", 1, ClanFyPlugin.colors(c, problems).size());
        assertEquals(problems.toString(), 3, problems.size());
    }

    /** The file of the owner has the one of the jar behind it, as in the game. */
    @Test
    public void whatTheOwnerTakesOutStaysOut() throws Exception {
        YamlConfiguration c = new YamlConfiguration();
        c.loadFromString("levels:\n  2: {points: 1, coins: 5}\n  3: {points: 7}\nroles:\n  deputy: {kick: true}");
        c.setDefaults(yaml("config.yml"));
        List<String> problems = new ArrayList<>();
        Rules r = ClanFyPlugin.rules(c, problems);
        assertEquals("[Need[points=1, coins=5], Need[points=7, coins=0]]", r.levels().toString());
        assertEquals("[config.yml, levels.3.coins is missing, so it costs none of them]", problems.toString());
        assertEquals("[KICK]", r.rights().get(Clan.Role.DEPUTY).toString());
        c = new YamlConfiguration();
        c.setDefaults(yaml("config.yml"));
        assertEquals("nothing at all: as in the jar", 19, ClanFyPlugin.rules(c, new ArrayList<>()).levels().size());
        assertEquals(21, ClanFyPlugin.colors(c, new ArrayList<>()).size());
        assertEquals(5, ClanFyPlugin.rules(c, new ArrayList<>()).rights().get(Clan.Role.DEPUTY).size());
    }

    /** Every text the code asks for by its whole name is there. */
    @Test
    public void nothingIsMissing() throws Exception {
        YamlConfiguration y = yaml(LANGUAGES[0]);
        Pattern path = Pattern.compile("\"((?:general|create|invite|clan|confirm|chat|spot|glow|admin|role|answer|time)\\.[a-z-]*[a-z])\"");
        int n = 0;
        try (Stream<java.nio.file.Path> all = Files.walk(new File("src/main/java").toPath())) {
            for (java.nio.file.Path p : all.filter(x -> x.toString().endsWith(".java")).toList()) {
                Matcher m = path.matcher(Files.readString(p));
                while (m.find()) {
                    if (!yaml("config.yml").contains(m.group(1))) {
                        n++;
                        assertNotNull(p + ": " + m.group(1), y.get(m.group(1)));
                    }
                }
            }
        }
        for (String mode : List.of("off", "leader", "always")) {
            assertTrue(mode, y.isString("glow.mode-" + mode) && y.isString("gui.lines.mode-" + mode));
        }
        assertTrue(String.valueOf(n), n > 50);
        assertEquals("", Colors.parse(""));
    }
}
