package me.tearsmilk.kitfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Files of the first jar on the server of an owner. */
public class UpgradeTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> lost = new ArrayList<>();

    private static String jar(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/resources/" + name).toPath()), StandardCharsets.UTF_8);
    }

    private String upgrade(String name, String text) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        boolean texts = name.startsWith("messages");
        String key = texts ? "texts-version" : "file-version";
        String before = jar("old/" + Upgrade.version(f, key) + "/" + name);
        assertNotNull(name, Upgrade.file(f, key, before, jar(name), !texts, lost));
        assertNull("only once", Upgrade.file(f, key, before, jar(name), !texts, lost));
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void untouchedFilesAreReplaced() throws Exception {
        for (String name : new String[] {"config.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/1/" + name)));
        }
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            assertEquals(name, jar(name), upgrade(name, jar("old/2/" + name)));
        }
    }

    /** Window titles became plain grey: only where the owner never wrote his own. */
    @Test
    public void greyWindowTitlesOnlyWhereUntouched() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("messages_ru_ru.yml", jar("old/2/messages_ru_ru.yml").replace("title: \"<gradient:{#deep}:{#dark}>&lЧто может выпасть</gradient>\"", "title: \"&cМоё\"")));
        assertEquals("&cМоё", y.getString("gui.mystery.title"));
        assertEquals("{#window}Киты", y.getString("gui.main.title"));
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("config.yml", jar("old/1/config.yml").replace("provider: auto", "provider: vault").replace("glow: true", "glow: false").replace("commands: [kit, kits]", "commands: [kit]")));
        assertEquals("vault", y.getString("economy.provider"));
        assertEquals("[kit]", y.getStringList("commands").toString());
        assertTrue(!y.getBoolean("bundles.glow"));
        assertEquals("the plain bundle", "BUNDLE|ENDER_CHEST|CHEST", y.getString("bundles.material"));
        assertTrue(y.getBoolean("import.auto"));
        assertTrue(y.isConfigurationSection("categories.media"));
        assertTrue(lost.toString(), lost.isEmpty());
        y.loadFromString(upgrade("config.yml", jar("old/1/config.yml").replace("material: ORANGE_BUNDLE|BUNDLE|ENDER_CHEST|CHEST", "material: \"nexo:bag\"")));
        assertEquals("nexo:bag", y.getString("bundles.material"));
        y.loadFromString(upgrade("messages_ru_ru.yml", jar("old/1/messages_ru_ru.yml").replace("prefix: \"", "prefix: \"!")));
        assertTrue(y.getString("prefix").startsWith("!"));
        assertTrue(y.getString("box.rest").contains("ждёт тебя"));
    }

    /** Window titles became darker: the palette colour changes only where the owner never set his own. */
    @Test
    public void darkerWindowTitlesOnlyWhereUntouched() throws Exception {
        assertEquals(jar("config.yml"), upgrade("config.yml", jar("old/2/config.yml")));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(upgrade("config.yml", jar("old/2/config.yml").replace("window: \"#7F7F7F\"", "window: \"#123456\"")));
        assertEquals("#123456", y.getString("style.palette.window"));
    }
}
