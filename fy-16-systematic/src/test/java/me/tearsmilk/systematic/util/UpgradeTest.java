package me.tearsmilk.systematic.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Files of older jars: in the first the currency still had another name, in the second players could order it. */
public class UpgradeTest {

    private static final String[] ALL = {"config.yml", "menus.yml", "mechanics/pebbles.yml", "messages_ru_ru.yml", "messages_en_en.yml"};

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> lost = new ArrayList<>();

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private static String original(int wanted, int asked, String name) throws IOException {
        assertEquals("the original of his own version", wanted, asked);
        return Files.readString(new File("src/main/resources/old/" + asked + "/" + name).toPath());
    }

    private String upgrade(int version, String name, String text) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.createDirectories(f.getParentFile().toPath());
        Files.writeString(f.toPath(), text);
        boolean texts = name.startsWith("messages");
        String key = texts ? "texts-version" : "file-version";
        File copy = Upgrade.file(f, key, v -> original(version, v, name), jar(name), !texts, lost);
        assertNotNull(name, copy);
        assertEquals("the old one is kept", text, Files.readString(copy.toPath()));
        assertNull("only once", Upgrade.file(f, key, v -> original(version, v, name), jar(name), !texts, lost));
        return Files.readString(f.toPath());
    }

    @Test
    public void untouchedFilesAreReplaced() throws Exception {
        for (String name : ALL) {
            for (int v = 1; v <= 9; v++) {
                if (v >= 4 && !name.startsWith("messages")) {
                    continue; // has not changed since
                }
                assertEquals(name, jar(name), upgrade(v, name, jar("old/" + v + "/" + name)));
            }
            assertFalse(name, jar(name).toLowerCase().contains("камеш"));
        }
        assertTrue(jar("old/1/messages_ru_ru.yml").contains("Камешек"));
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        String old = jar("old/1/mechanics/pebbles.yml");
        y.loadFromString(upgrade(1, "mechanics/pebbles.yml", old.replace("min-price: 50000", "min-price: 70000").replace("simple_dungeon: {chance: 40, amount: 1-3}", "simple_dungeon: {chance: 99, amount: 5}")));
        assertFalse("nobody orders any more", y.contains("min-price"));
        assertEquals(99, y.getInt("loot.simple_dungeon.chance"));
        assertEquals("special-only", y.getString("storage"));
        assertEquals(8, y.getInt("chest.per-region"));
        y.loadFromString(upgrade(1, "messages_ru_ru.yml", jar("old/1/messages_ru_ru.yml").replace("not-here: \"", "not-here: \"!")));
        assertTrue(y.getString("pebble.not-here").startsWith("!"));
        assertTrue(y.getString("prefix").contains("Штуковины"));
        y.loadFromString(upgrade(1, "config.yml", jar("old/1/config.yml").replace("title: \"#E8ECF1\"", "title: \"#111111\"")));
        assertEquals("#111111", y.getString("style.palette.title"));
        assertEquals("gold for the values", "#FFD54F", y.getString("style.palette.accent"));
        y.loadFromString(upgrade(2, "mechanics/pebbles.yml", jar("old/2/mechanics/pebbles.yml").replace("max-orders: 5", "max-orders: 9").replace("per-region: 8", "per-region: 3")));
        assertEquals(3, y.getInt("chest.per-region"));
        assertFalse(y.contains("max-orders"));
        y.loadFromString(upgrade(2, "messages_ru_ru.yml", jar("old/2/messages_ru_ru.yml").replace("ordered: \"", "ordered: \"!").replace("title: \"{#main}Больше", "title: \"!Больше")));
        assertTrue(y.getString("top.title").startsWith("!"));
        assertFalse(y.contains("exchange.ordered"));
        assertEquals("[]", lost.toString());
    }

    @Test
    public void titlesOfVersionOneGetTheirColour() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        String old = jar("old/1/mechanics/titles.yml");
        assertEquals("the untouched file becomes the new one", jar("mechanics/titles.yml"), upgrade(1, "mechanics/titles.yml", old));
        String own = old.replace("titles:\n", "titles:\n  boss: {text: \"&#FF0000Босс\", rarity: top, date: \"01.01.2027\"}\n");
        y.loadFromString(upgrade(1, "mechanics/titles.yml", own));
        assertEquals("his own title stays", "&#FF0000Босс", y.getString("titles.boss.text"));
        assertEquals("#3FD8F0", y.getString("titles.loli.color"));
        assertEquals(2, y.getInt("file-version"));
        assertEquals("[]", lost.toString());
    }

    @Test
    public void theExchangeFileGetsTheNewRateText() throws Exception {
        for (int v = 1; v <= 3; v++) {
            String old = jar("old/" + v + "/mechanics/exchange.yml");
            assertEquals(jar("mechanics/exchange.yml"), upgrade(v, "mechanics/exchange.yml", old));
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(upgrade(v, "mechanics/exchange.yml", old.replace("hours: 48", "hours: 24")));
            assertEquals("his own hours stay", 24, y.getInt("hours"));
            assertEquals("an untouched step becomes 8", 8, y.getInt("step"));
            assertEquals(4, y.getInt("file-version"));
            y.loadFromString(upgrade(v, "mechanics/exchange.yml", old.replaceAll("step: [12]\\n", "step: 5\n")));
            assertEquals("his own step stays", 5, y.getInt("step"));
        }
    }

    @Test
    public void theAuctionIsNotBlockedAnyMore() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        for (int v = 1; v <= 3; v++) {
            String old = jar("old/" + v + "/mechanics/pebbles.yml");
            assertTrue(old.contains("blocked-commands: [ah sell, auction sell]"));
            String own = old.replace("blocked-commands: [ah sell, auction sell]", "blocked-commands: [ah sell, shop sell, Auction Sell, \"/warp sell\"]");
            y.loadFromString(upgrade(v, "mechanics/pebbles.yml", Upgrade.unblockAuction(own)));
            assertEquals("exactly those two leave, his own stay", List.of("shop sell", "/warp sell"), y.getStringList("blocked-commands"));
            assertEquals(4, y.getInt("file-version"));
            y.loadFromString(upgrade(v, "mechanics/pebbles.yml", Upgrade.unblockAuction(old)));
            assertEquals("the untouched default: none", List.of(), y.getStringList("blocked-commands"));
        }
        String block = jar("old/3/mechanics/pebbles.yml").replace("blocked-commands: [ah sell, auction sell]", "blocked-commands:\n  - ah sell\n  - kit sell");
        y.loadFromString(Upgrade.unblockAuction(block));
        assertEquals(List.of("kit sell"), y.getStringList("blocked-commands"));
        String now = jar("mechanics/pebbles.yml");
        assertTrue("a file of version 4 is left alone", Upgrade.unblockAuction(now.replace("blocked-commands: []", "blocked-commands: [ah sell]")).contains("[ah sell]"));
        assertEquals("[]", lost.toString());
    }

    @Test
    public void textsOfVersionFourGetTheCredits() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade(4, "messages_ru_ru.yml", jar("old/4/messages_ru_ru.yml").replace("not-here: \"", "not-here: \"!")));
        assertTrue("his line stays", y.getString("pebble.not-here").startsWith("!"));
        assertEquals(10, y.getInt("texts-version"));
        assertEquals(7, y.getStringList("titles.tag.lore").size());
        assertTrue(y.getString("credits.own").contains("{n|кредит|кредита|кредитов}"));
        assertEquals(4, y.getStringList("credits.help").size());
        assertTrue(y.getString("general.reloaded-error") != null);
        assertEquals("[]", lost.toString());
    }

    /** Version 1 of traps/config.yml had one trap: what the owner changed there is found and can be written at its new place. */
    @Test
    public void trapsOfVersionOne() throws Exception {
        String before = jar("old/1/traps/config.yml");
        String own = before.replace("duration: 15", "duration: 20").replace("  - \"I\"\n    - \"I\"", "  - \"I\"\n    - \"I\"");
        java.util.Map<String, Object> changed = Upgrade.changed(own, before);
        assertEquals(java.util.Map.of("trap.duration", 20), changed);
        String now = jar("traps/config.yml");
        File f = dir.newFile("traps.yml");
        Files.writeString(f.toPath(), own);
        assertNotNull(Upgrade.file(f, "file-version", v -> before, now, true, lost));
        String next = Upgrade.put(Files.readString(f.toPath()), "types.trap1.duration", 20, lost);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(next);
        assertEquals(20, y.getInt("types.trap1.duration"));
        assertEquals("the second kind keeps its own", 15, y.getInt("types.trap2.duration"));
        assertEquals(2, y.getInt("file-version"));
        assertTrue(next.contains("# Можно ли уйти из неё ливалкой."));
    }
}
