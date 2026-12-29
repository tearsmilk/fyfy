package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Files of the first version on the server of an owner. */
public class UpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private final java.util.List<String> lost = new java.util.ArrayList<>();

    private static String jar(String name) throws Exception {
        File f = new File("src/main/resources/" + name);
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null; // like the jar: an older version that is not there
    }

    private static String key(String name) {
        return name.startsWith("messages") ? "texts-version" : "file-version";
    }

    private File file(String name, String text) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private File upgrade(File f) throws Exception {
        return Upgrade.file(f, key(f.getName()), jar("old/" + Upgrade.version(f, key(f.getName())) + "/" + f.getName()), jar(f.getName()), !f.getName().startsWith("messages"), lost);
    }

    /** Window titles became plain grey: only where the owner never wrote his own. */
    @Test
    public void greyWindowTitlesOnlyWhereUntouched() throws Exception {
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            File f = file(name, jar("old/3/" + name));
            assertNotNull(name, upgrade(f));
            assertEquals(name, jar(name), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
        String own = jar("old/3/messages_ru_ru.yml").replace("title: \"<gradient:{#deep}:{#dark}>Этапы и награды</gradient>\"", "title: \"&cМои этапы\"");
        File f = file("messages_ru_ru.yml", own);
        upgrade(f);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        assertEquals("his own title stays", "&cМои этапы", y.getString("gui.stages.title"));
        assertEquals("{#window}Торговля", y.getString("gui.main.title"));
    }

    @Test
    public void untouchedFilesAreReplaced() throws Exception {
        for (String name : new String[] {"config.yml", "menus.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            String old = jar("old/1/" + name);
            File f = file(name, old.replace("\n", "\r\n"));
            File copy = upgrade(f);
            assertNotNull(name, copy);
            assertTrue(copy.getName(), copy.getName().contains("before-update"));
            assertArrayEquals(old.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8), Files.readAllBytes(copy.toPath()));
            assertEquals(name, jar(name), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            assertNull("only once", upgrade(f));
        }
    }

    @Test
    public void filesOfTheSecondVersionToo() throws Exception {
        for (String name : new String[] {"config.yml", "menus.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            File f = file(name, jar("old/2/" + name));
            assertNotNull(name, upgrade(f));
            assertEquals(name, jar(name), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
        String own = jar("old/2/config.yml").replace("    accent: \"#7CC7FF\"", "    accent: \"#123456\"");
        File f = file("config.yml", own);
        upgrade(f);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        assertEquals("his own colour stays", "#123456", y.getString("style.palette.accent"));
        assertEquals("the new look elsewhere", "#E8ECF1", y.getString("style.palette.text"));
        assertEquals("Скупщик", y.getString("buyer-name"));
        assertTrue(y.isConfigurationSection("daily.tasks"));
    }

    @Test
    public void changesOfTheOwnerGoIntoTheNewFile() throws Exception {
        String own = jar("old/1/config.yml").replace("aliases: [buyer, skupka, sell]", "aliases: [buyer]").replace("  minutes: 60\n  # Сколько", "  minutes: 30\n  # Сколько")
                .replace("  elite: 1.5\n", "  king: 2\n").replace("provider: auto", "provider: vault");
        File f = file("config.yml", own);
        upgrade(f);
        String now = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        YamlConfiguration y = SafeFile.parse(Files.readAllBytes(f.toPath()));
        assertEquals("[buyer]", y.getStringList("aliases").toString());
        assertEquals(30, y.getInt("rotation.minutes"));
        assertEquals("[vip, premium, king]", y.getConfigurationSection("multipliers").getKeys(false).toString());
        assertEquals("vault", y.getString("economy.provider"));
        assertEquals("an untouched colour of the old look takes the new one", "#FFD54F", y.getString("style.palette.accent"));
        assertEquals("the comments are the new ones, none is lost", jar("config.yml").split("#").length, now.split("#").length);
    }

    @Test
    public void anEmptiedSectionStaysEmpty() throws Exception {
        String old = jar("old/1/config.yml");
        String own = old.replaceFirst("multipliers:\n(  \\w+: [\\d.]+\n)+", "multipliers: {}\n");
        assertTrue(!own.equals(old));
        File f = file("config.yml", own);
        upgrade(f);
        String now = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertTrue(now.contains("multipliers: {}"));
        assertEquals("nothing else is different", jar("config.yml").replaceFirst("multipliers:\n(  \\w+: [\\d.]+\n)+", "multipliers: {}\n"), now);
        YamlConfiguration y = SafeFile.parse(Files.readAllBytes(f.toPath()));
        YamlConfiguration jar = new YamlConfiguration();
        jar.loadFromString(jar("config.yml"));
        y.setDefaults(jar);
        assertEquals("the ranks of the jar do not come back", "[]", y.getConfigurationSection("multipliers").getKeys(false).toString());
        assertEquals("[]", lost.toString());
    }

    @Test
    public void whatFindsNoPlaceIsNamed() throws Exception {
        assertEquals("a: 5\n", Upgrade.merge("a:\n  b: 2\n", "a:\n  b: 1\n", "a: 5\n", true, lost).trim() + "\n");
        assertEquals("a value where he has a section, and that key is gone: nothing to say", "[]", lost.toString());
        assertEquals("his section wins over a new value", "a: 5\nmine: {x: 1}\n", Upgrade.merge("a: 5\nmine:\n  x: 1\n", "a: 5\n", "a: 5\nmine: 7\n", true, lost));
        assertEquals("[]", lost.toString());
        assertEquals("{a: 5}\n", Upgrade.merge("a: 6\n", "a: 5\n", "{a: 5}\n", true, lost));
        assertEquals("[a]", lost.toString());
    }

    @Test
    public void textsAndButtons() throws Exception {
        String own = jar("old/1/messages_ru_ru.yml").replace("no-permission: \"&cНет прав.\"", "no-permission: \"&4Нельзя!\"")
                .replace("hand: {name: \"&aПродать то, что в руке\"}", "hand: {name: \"&aМоё\"}").replace("  COAL: \"Уголь\"", "  COAL: \"Уголёк\"\n  my_sword: \"Меч\"");
        assertTrue(own.contains("Моё") && own.contains("Меч") && own.contains("Нельзя"));
        File f = file("messages_ru_ru.yml", own);
        upgrade(f);
        YamlConfiguration y = SafeFile.parse(Files.readAllBytes(f.toPath()));
        assertEquals("&4Нельзя!", y.getString("general.no-permission"));
        assertEquals("Уголёк", y.getString("items.COAL"));
        assertEquals("Меч", y.getString("items.my_sword"));
        assertNull("a menu that is gone does not come back", y.get("gui.buyer"));
        assertTrue(y.getString("sell.sold").contains("{#good}"));
        assertEquals(4, y.getInt("texts-version"));

        File m = file("menus.yml", jar("old/1/menus.yml").replace("filler: {enabled: true, item: GRAY_STAINED_GLASS_PANE}", "filler: {enabled: true, item: BLACK_STAINED_GLASS_PANE}"));
        upgrade(m);
        YamlConfiguration n = SafeFile.parse(Files.readAllBytes(m.toPath()));
        assertEquals("BLACK_STAINED_GLASS_PANE", n.getString("filler.item"));
        assertTrue(n.getBoolean("filler.enabled"));
        assertEquals(40, n.getInt("main.season.slot"));
    }

    @Test
    public void aBrokenFileWaits() throws Exception {
        File f = file("config.yml", "language: ru_ru\n : : [");
        try {
            upgrade(f);
            throw new AssertionError("it said nothing");
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            assertEquals("language: ru_ru\n : : [", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
    }

    /** Window titles became darker: the palette colour changes only where the owner never set his own. */
    @Test
    public void darkerWindowTitlesOnlyWhereUntouched() throws Exception {
        File f = file("config.yml", jar("old/3/config.yml"));
        assertNotNull(upgrade(f));
        assertEquals(jar("config.yml"), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        f = file("config.yml", jar("old/3/config.yml").replace("window: \"#7F7F7F\"", "window: \"#123456\""));
        assertNotNull(upgrade(f));
        assertEquals("#123456", YamlConfiguration.loadConfiguration(f).getString("style.palette.window"));
        f = file("config.yml", jar("old/3/config.yml"));
        upgrade(f);
        assertEquals("#555555", YamlConfiguration.loadConfiguration(f).getString("style.palette.window"));
    }
}
