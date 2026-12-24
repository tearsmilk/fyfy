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

    private static String jar(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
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
        return Upgrade.file(f, key(f.getName()), jar("old/1/" + f.getName()), jar(f.getName()), !f.getName().startsWith("messages"));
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
        assertEquals("#7CC7FF", y.getString("style.palette.accent"));
        assertEquals("the comments are the new ones, none is lost", jar("config.yml").split("#").length, now.split("#").length);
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
        assertEquals(2, y.getInt("texts-version"));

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
}
