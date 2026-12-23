package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.eruption.Scatter;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The files in the jar speak of lists and materials that exist, on the oldest server too. */
public class BundledLootTest {

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    @Test
    public void everyLineOfEveryListIsGood() {
        ConfigurationSection tables = yaml("loot.yml").getConfigurationSection("tables");
        Set<String> ids = tables.getKeys(false);
        List<String> bad = new ArrayList<>();
        int lines = 0;
        for (String id : ids) {
            for (Map<?, ?> entry : tables.getMapList(id + ".entries")) {
                lines++;
                int kinds = 0;
                for (String key : new String[]{"item", "money", "command", "table"}) {
                    kinds += entry.containsKey(key) ? 1 : 0;
                }
                if (kinds != 1) {
                    bad.add(id + ": " + entry);
                }
                if (entry.containsKey("table") && !ids.contains(String.valueOf(entry.get("table")))) {
                    bad.add(id + " -> " + entry.get("table"));
                }
                if (entry.containsKey("item")) {
                    String[] names = String.valueOf(entry.get("item")).split("\\|");
                    if (Material.getMaterial(names[names.length - 1]) == null) {
                        bad.add(id + ": " + entry.get("item") + " is not there on 1.16.5");
                    }
                }
            }
        }
        assertEquals(Collections.emptyList(), bad);
        assertTrue("only " + lines + " lines", lines > 80);
    }

    @Test
    public void everyVolcanoHasItsOwnList() {
        Set<String> ids = yaml("loot.yml").getConfigurationSection("tables").getKeys(false);
        YamlConfiguration volcanoes = yaml("volcanoes.yml");
        ConfigurationSection kinds = volcanoes.isConfigurationSection("volcanoes") ? volcanoes.getConfigurationSection("volcanoes") : volcanoes;
        List<String> bad = new ArrayList<>();
        int found = 0;
        for (String id : kinds.getKeys(false)) {
            ConfigurationSection eruption = kinds.getConfigurationSection(id + ".eruption");
            if (eruption == null) {
                continue;
            }
            found++;
            if (!ids.contains(String.valueOf(eruption.getString("loot")))) {
                bad.add(id + ": loot " + eruption.getString("loot"));
            }
            try {
                Scatter.Pattern.valueOf(String.valueOf(eruption.getString("pattern")).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                bad.add(id + ": pattern " + eruption.getString("pattern"));
            }
        }
        assertEquals(Collections.emptyList(), bad);
        assertEquals(10, found);
        YamlConfiguration config = yaml("config.yml");
        for (String place : config.getConfigurationSection("best.places").getKeys(false)) {
            assertTrue(ids.contains(config.getString("best.places." + place + ".loot")));
        }
        assertTrue(ids.contains("heart"));
    }
}
