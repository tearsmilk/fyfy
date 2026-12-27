package me.tearsmilk.systematic.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Files of the first jar, when the currency still had another name. */
public class UpgradeTest {

    private static final String[] ALL = {"config.yml", "menus.yml", "mechanics/pebbles.yml", "messages_ru_ru.yml", "messages_en_en.yml"};

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final List<String> lost = new ArrayList<>();

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    private String upgrade(String name, String text) throws Exception {
        File f = new File(dir.getRoot(), name);
        Files.createDirectories(f.getParentFile().toPath());
        Files.writeString(f.toPath(), text);
        boolean texts = name.startsWith("messages");
        String key = texts ? "texts-version" : "file-version";
        File copy = Upgrade.file(f, key, jar("old/1/" + name), jar(name), !texts, lost);
        assertNotNull(name, copy);
        assertEquals("the old one is kept", text, Files.readString(copy.toPath()));
        assertNull("only once", Upgrade.file(f, key, jar("old/1/" + name), jar(name), !texts, lost));
        return Files.readString(f.toPath());
    }

    @Test
    public void untouchedFilesAreReplaced() throws Exception {
        for (String name : ALL) {
            assertEquals(name, jar(name), upgrade(name, jar("old/1/" + name)));
            assertFalse(name, jar(name).toLowerCase().contains("камеш"));
        }
        assertTrue(jar("old/1/messages_ru_ru.yml").contains("Камешек"));
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        String old = jar("old/1/mechanics/pebbles.yml");
        y.loadFromString(upgrade("mechanics/pebbles.yml", old.replace("min-price: 50000", "min-price: 70000").replace("simple_dungeon: {chance: 40, amount: 1-3}", "simple_dungeon: {chance: 99, amount: 5}")));
        assertEquals(70000, y.getInt("min-price"));
        assertEquals(99, y.getInt("loot.simple_dungeon.chance"));
        assertEquals("special-only", y.getString("storage"));
        assertEquals(8, y.getInt("chest.per-region"));
        y.loadFromString(upgrade("messages_ru_ru.yml", jar("old/1/messages_ru_ru.yml").replace("closed: \"", "closed: \"!")));
        assertTrue(y.getString("exchange.closed").startsWith("!"));
        assertTrue(y.getString("prefix").contains("Штуковины"));
        y.loadFromString(upgrade("config.yml", jar("old/1/config.yml").replace("title: \"#E8ECF1\"", "title: \"#111111\"")));
        assertEquals("#111111", y.getString("style.palette.title"));
        assertEquals("gold for the values", "#FFD54F", y.getString("style.palette.accent"));
        assertEquals("[]", lost.toString());
    }
}
