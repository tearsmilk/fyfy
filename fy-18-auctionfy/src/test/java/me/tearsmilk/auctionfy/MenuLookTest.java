package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.util.Colors;
import me.tearsmilk.auctionfy.util.Palette;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** How the descriptions in the menus look: narrow enough, colours that exist, silver and gold where they belong. */
public class MenuLookTest {

    private static final String[] FILES = {"messages", "market", "bids"};
    /** Lines of these go to the chat, which is wide. */
    private static final Pattern CHAT = Pattern.compile("(prefix|say|sell|news|time|sorts|categories)(\\..*)?|market\\.(total-too-high|too-cheap|auto-.*|time\\..*)|bids\\.ended");
    /** About 38 letters of the font of the game. */
    private static final int WIDEST = 38 * 6;

    private static YamlConfiguration yaml(String name) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Files.readString(new File("src/main/resources/" + name).toPath()));
        return y;
    }

    @BeforeClass
    public static void palette() throws Exception {
        List<String> problems = new ArrayList<>();
        Palette.load(null, yaml("config.yml").getConfigurationSection("style.palette"), problems);
        assertEquals(List.of(), problems);
    }

    /** Pixels of the font of the game, near enough; codes take none. */
    static int width(String parsed) {
        int w = 0;
        boolean bold = false;
        for (int i = 0; i < parsed.length(); i++) {
            char c = parsed.charAt(i);
            if (c == '\u00a7' && i + 1 < parsed.length()) {
                char k = Character.toLowerCase(parsed.charAt(++i));
                bold = k == 'l' || bold && "kmno".indexOf(k) >= 0;
                continue;
            }
            int one = c == ' ' ? 4 : "il.,:;!|'".indexOf(c) >= 0 ? 2 : "tI[]".indexOf(c) >= 0 ? 4 : "fk<>".indexOf(c) >= 0 ? 5 : 6;
            w += one + (bold && c != ' ' ? 1 : 0);
        }
        return w;
    }

    private static List<String[]> lines() throws Exception {
        List<String[]> out = new ArrayList<>();
        for (String f : FILES) {
            for (String lang : new String[] {"ru_ru", "en_en"}) {
                YamlConfiguration y = yaml(f + "_" + lang + ".yml");
                for (String key : y.getKeys(true)) {
                    if (y.isConfigurationSection(key) || CHAT.matcher(key).matches() || key.endsWith("-version")) {
                        continue;
                    }
                    List<String> texts = y.isList(key) ? y.getStringList(key) : List.of(String.valueOf(y.get(key)));
                    for (String t : String.join("\n", texts).split("\n", -1)) { // a text may be several lines
                        out.add(new String[] {f + "_" + lang + ".yml " + key, t});
                    }
                }
            }
        }
        return out;
    }

    @Test
    public void narrowEnough() throws Exception {
        for (String[] l : lines()) {
            String parsed = Colors.parse(Palette.apply(l[1].replaceAll("\\{(?!#)[a-z-]+(\\|[^}]*)?}", "")));
            assertTrue(l[0] + " is too wide (" + width(parsed) + " px): " + l[1], width(parsed) <= WIDEST);
        }
    }

    @Test
    public void everyColourHasAName() throws Exception {
        Map<String, String> known = Palette.colors();
        Matcher m = Pattern.compile("\\{#([a-z0-9-]+)}").matcher("");
        for (String[] l : lines()) {
            m.reset(l[1]);
            while (m.find()) {
                assertTrue(l[0] + ": no colour " + m.group(1), known.containsKey(m.group(1)));
            }
        }
    }

    @Test
    public void silverAndGold() throws Exception {
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            YamlConfiguration y = yaml("messages_" + lang + ".yml");
            assertTrue(y.getString("gui.lines.other").contains("{#silver}:{#silver-end}"));
            assertTrue(y.getString("gui.lines.chosen").startsWith("<gradient:{#accent}"));
            for (String key : new String[] {"gui.main.help.lore", "gui.main.help-bids.lore"}) {
                List<String> lore = y.getStringList(key);
                assertTrue(lore.size() > 10);
                lore.stream().skip(1).forEach(line -> assertTrue(key + ": " + line, line.startsWith("{#bar}┃")));
                assertTrue(lore.contains("{#bar}┃"));
            }
            for (String key : new String[] {"gui.main.to-bids.lore", "gui.main.to-market.lore"}) {
                List<String> lore = y.getStringList(key);
                assertTrue(lore.get(lore.size() - 1).contains("►"));
                assertTrue(lore.get(0).trim().startsWith("<gradient:{#accent}"));
            }
        }
        // no flat grey is left in the descriptions
        for (String[] l : lines()) {
            assertTrue(l[0] + ": " + l[1], !l[1].contains("{#soft}") && !l[1].contains("{#dark}┃"));
        }
    }

    @Test
    public void boldStaysInAGradient() {
        String s = Colors.parse("<gradient:#FFD54F:#FFECB3><b>Аукцион</b></gradient>");
        // every letter has a colour of its own, and a colour ends bold: it has to come again after each one
        for (String part : s.split("\u00a7x")) {
            if (!part.isEmpty()) {
                assertTrue(s, part.replaceAll("\u00a7[0-9a-f]", "").startsWith("\u00a7l"));
            }
        }
    }

    /** A file of the owner from version 1 gets the new look and keeps what he changed. */
    @Test
    public void oldFilesComeUpToDate() throws Exception {
        for (String f : FILES) {
            for (String lang : new String[] {"ru_ru", "en_en"}) {
                String name = f + "_" + lang + ".yml";
                String before = Files.readString(new File("src/main/resources/old/1/" + name).toPath());
                String now = Files.readString(new File("src/main/resources/" + name).toPath());
                assertTrue(name, yaml(name).getInt("texts-version") >= 2);
                String own = before.replaceFirst("(?m)^prefix: .*$", "prefix: \"MINE \"").replaceFirst("(?m)^(  [a-z-]+:\\n    [a-z-]+: )\".*\"$", "$1\"MINE\"");
                List<String> lost = new ArrayList<>();
                String out = me.tearsmilk.auctionfy.util.Upgrade.merge(own, before, now, false, lost);
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(out);
                assertEquals(name, List.of(), lost);
                assertEquals(name, yaml(name).getInt("texts-version"), y.getInt("texts-version"));
                if (f.equals("messages")) {
                    assertEquals("MINE ", y.getString("prefix"));
                    assertTrue(y.getStringList("gui.main.help.lore").contains("{#bar}┃"));
                }
            }
        }
        String before = Files.readString(new File("src/main/resources/old/1/config.yml").toPath());
        String out = me.tearsmilk.auctionfy.util.Upgrade.merge(before.replace("tax: 0", "tax: 5"), before, Files.readString(new File("src/main/resources/config.yml").toPath()), true, new ArrayList<>());
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(out);
        assertEquals(5, y.getInt("tax"));
        assertEquals("#E8ECF1", y.getString("style.palette.silver"));
    }

    @Test
    public void tones() {
        assertEquals(new AuctionFyPlugin.Tone("entity.villager.yes", 0.5f, 1.1f), AuctionFyPlugin.Tone.of("Entity.Villager.Yes 0.5 1.1"));
        assertEquals(new AuctionFyPlugin.Tone("ui.button.click", 0.5f, 1f), AuctionFyPlugin.Tone.of("ui.button.click"));
        assertEquals(new AuctionFyPlugin.Tone("a", 1f, 2f), AuctionFyPlugin.Tone.of("a 7 9"));
        assertEquals(new AuctionFyPlugin.Tone("a", 0.3f, 1f), AuctionFyPlugin.Tone.of("a 0,3 loud"));
        assertEquals(null, AuctionFyPlugin.Tone.of(""));
        assertEquals(null, AuctionFyPlugin.Tone.of(null));
    }

    /** Every sound of config.yml is a sound of the game, calm, and each kind of action has its own; an untouched old one becomes the new one. */
    @Test
    public void calmSounds() throws Exception {
        YamlConfiguration c = yaml("config.yml");
        Class<?> sounds = Class.forName("org.bukkit.Sound", false, getClass().getClassLoader());
        List<String> kinds = List.of("open", "search", "mode", "page", "sort", "category", "refresh", "help", "back", "own", "box", "lot", "confirm", "pieces", "plus-1", "plus-10",
                "minus-1", "minus-10", "bought", "bought-pieces", "put", "withdrawn", "taken", "bid", "outbid", "won", "sold", "expired", "refused", "click");
        assertEquals(new java.util.TreeSet<>(kinds), new java.util.TreeSet<>(c.getConfigurationSection("sounds").getKeys(false)));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String what : kinds) {
            AuctionFyPlugin.Tone t = AuctionFyPlugin.Tone.of(c.getString("sounds." + what));
            sounds.getDeclaredField(t.key().toUpperCase(java.util.Locale.ROOT).replace('.', '_'));
            assertTrue(what, t.volume() >= 0.4f && t.volume() <= 0.6f && t.pitch() >= 0.8f && t.pitch() <= 1.5f);
            assertTrue(what, !t.key().matches(".*(chest|button|didgeridoo|bass|levelup|anvil|explode|hurt).*"));
            assertTrue(what + " sounds like another one", seen.add(t.key() + " " + t.pitch()));
        }
        // the kinds the code plays are all in the file
        java.util.regex.Matcher m = Pattern.compile("sound\\([a-z]+, \"([a-z0-9-]+)\"").matcher("");
        for (File f : Files.walk(new File("src/main/java").toPath()).map(java.nio.file.Path::toFile).filter(f -> f.getName().endsWith(".java")).toList()) {
            m.reset(Files.readString(f.toPath()));
            while (m.find()) {
                assertTrue(f.getName() + ": " + m.group(1), kinds.contains(m.group(1)));
            }
        }
        for (int v = 1; v <= 3; v++) {
            String before = Files.readString(new File("src/main/resources/old/" + v + "/config.yml").toPath());
            String own = before.replaceFirst("(?m)^  bid: .*$", "  bid: my.own.sound");
            String out = me.tearsmilk.auctionfy.util.Upgrade.merge(own, before, Files.readString(new File("src/main/resources/config.yml").toPath()), true, new ArrayList<>());
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(out);
            assertEquals("block.amethyst_block.chime 0.5 1.1", y.getString("sounds.open"));
            assertEquals("entity.villager.celebrate 0.5 1.0", y.getString("sounds.won"));
            assertEquals("my.own.sound", y.getString("sounds.bid"));
        }
    }

    /** Window titles: plain dark grey #555555, nothing else; an untouched first grey becomes it, his own colour stays. */
    @Test
    public void greyTitles() throws Exception {
        assertEquals("#555555", Palette.colors().get("window"));
        String before = Files.readString(new File("src/main/resources/old/2/config.yml").toPath());
        String now = Files.readString(new File("src/main/resources/config.yml").toPath());
        assertEquals(now, me.tearsmilk.auctionfy.util.Upgrade.merge(before, before, now, true, new ArrayList<>()));
        YamlConfiguration mine = new YamlConfiguration();
        mine.loadFromString(me.tearsmilk.auctionfy.util.Upgrade.merge(before.replace("window: \"#7F7F7F\"", "window: \"#123456\""), before, now, true, new ArrayList<>()));
        assertEquals("#123456", mine.getString("style.palette.window"));
        assertEquals(4, mine.getInt("file-version"));
        int n = 0;
        for (String f : FILES) {
            for (String lang : new String[] {"ru_ru", "en_en"}) {
                YamlConfiguration y = yaml(f + "_" + lang + ".yml");
                for (String key : y.getKeys(true)) {
                    if (key.startsWith("gui.") && key.endsWith(".title")) {
                        String t = y.getString(key);
                        assertTrue(key + ": " + t, t.startsWith("{#window}") && !t.substring(9).matches(".*(\\{#|<|&|\u00a7).*"));
                        n++;
                    }
                }
            }
        }
        assertEquals(14, n); // 7 windows in each language
    }
}
