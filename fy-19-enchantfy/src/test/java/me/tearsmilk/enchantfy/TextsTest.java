package me.tearsmilk.enchantfy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Both languages have the same keys, every enchantment of config.yml has a name, and the texts parse. */
public class TextsTest {

    private static YamlConfiguration load(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    @Test
    public void sameKeys() {
        Set<String> ru = load("messages_ru_ru.yml").getKeys(true);
        Set<String> en = load("messages_en_en.yml").getKeys(true);
        List<String> onlyRu = new ArrayList<>(ru);
        onlyRu.removeAll(en);
        List<String> onlyEn = new ArrayList<>(en);
        onlyEn.removeAll(ru);
        assertTrue("only ru: " + onlyRu + ", only en: " + onlyEn, onlyRu.isEmpty() && onlyEn.isEmpty());
    }

    @Test
    public void everyEnchantmentHasAName() {
        YamlConfiguration c = load("config.yml");
        for (String lang : new String[] {"ru_ru", "en_en"}) {
            YamlConfiguration m = load("messages_" + lang + ".yml");
            for (String id : c.getConfigurationSection("enchants").getKeys(false)) {
                assertTrue(lang + " " + id, m.getString("enchants." + id + ".name", "").length() > 1);
                assertTrue(lang + " " + id, !m.getStringList("enchants." + id + ".description").isEmpty());
            }
            assertEquals(4, m.getStringList("book.chances").size());
            assertTrue(m.getString("book.name").contains(lang.equals("ru_ru") ? "Проклятая книга" : "Cursed book"));
        }
    }

    @Test
    public void versions() {
        assertEquals(1, load("config.yml").getInt("file-version"));
        assertEquals(1, load("messages_ru_ru.yml").getInt("texts-version"));
        assertEquals(1, load("messages_en_en.yml").getInt("texts-version"));
    }
}
