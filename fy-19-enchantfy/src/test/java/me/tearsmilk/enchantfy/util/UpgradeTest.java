package me.tearsmilk.enchantfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** This is the first version, so the next one is made up here. */
public class UpgradeTest {

    private static String jar(String name) throws Exception {
        return Files.readString(new File("src/main/resources/" + name).toPath());
    }

    @Test
    public void changesOfTheOwnerStay() throws Exception {
        String now = jar("config.yml");
        String next = now.replace("file-version: 1", "file-version: 2").replace("    fuse: 1\n", "    fuse: 1\n    something-new: 5\n");
        List<String> lost = new ArrayList<>();
        assertEquals("untouched: exactly the new one", next, Upgrade.merge(now, now, next, true, lost));
        String own = now.replace("    apply: 3\n", "    apply: 7\n").replace("    radius: [4, 8]", "    radius: [5, 10]").replace("      RAW_COPPER: {to: COPPER_INGOT, xp: 0.7}\n", "");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Upgrade.merge(own, now, next, true, lost));
        assertEquals(7, y.getInt("anvil.cost.apply"));
        assertEquals(5, y.getInt("anvil.cost.something-new"));
        assertEquals(List.of(5, 10), y.getIntegerList("enchants.magnet.radius"));
        assertTrue(y.contains("enchants.autosmelt.smelt.RAW_IRON"));
        assertEquals("an ore he took out stays out", false, y.contains("enchants.autosmelt.smelt.RAW_COPPER"));
        assertEquals(List.of(), lost);
    }

    @Test
    public void texts() throws Exception {
        String now = jar("messages_ru_ru.yml");
        String next = now.replace("texts-version: 1", "texts-version: 2");
        String own = now.replace("name: \"<gradient:{#book}:{#book-end}>Проклятая книга</gradient>\"", "name: \"&dСомнительная книга\"");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(Upgrade.merge(own, now, next, false, new ArrayList<>()));
        assertEquals("&dСомнительная книга", y.getString("book.name"));
        assertEquals(2, y.getInt("texts-version"));
    }
}
