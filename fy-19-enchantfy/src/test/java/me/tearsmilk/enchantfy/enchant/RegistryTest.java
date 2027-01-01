package me.tearsmilk.enchantfy.enchant;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Enchantments of the game cannot be made without a server, so here the game knows none of them. */
public class RegistryTest {

    @Test
    public void theBundledFile() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        List<String> problems = new ArrayList<>();
        Registry r = new Registry();
        r.load(y.getConfigurationSection("enchants"), problems, k -> null);
        assertEquals(List.of("drill", "magnet", "autosmelt", "farmer"), r.ids());
        assertEquals("the five of the game are reported: " + problems, 5, problems.size());
        assertEquals(List.of(3, 5, 7), r.get("drill").steps());
        assertEquals(Kind.CUSTOM, r.get("DRILL").kind());
        assertEquals(10, r.get("farmer").max());
        assertEquals(List.of(4, 8), r.get("magnet").settings().getIntegerList("radius"));
        assertEquals(20, r.get("farmer").settings().getInt("percent-per-level"));
        assertEquals(List.of("_SWORD"), r.get("farmer").items());
        assertArrayEquals(new int[] {30, 35, 35}, r.get("farmer").percent(2));
    }

    @Test
    public void allHaveTheUsualChancesAndTheirItems() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        for (String id : y.getConfigurationSection("enchants").getKeys(false)) {
            String c = "enchants." + id + ".chances.";
            assertEquals(id, List.of(30, 35, 35), List.of(y.getInt(c + "raise"), y.getInt(c + "keep"), y.getInt(c + "lower")));
        }
        assertEquals(List.of("_PICKAXE", "_SHOVEL"), y.getStringList("enchants.drill.items"));
        assertEquals(List.of("_PICKAXE"), y.getStringList("enchants.magnet.items"));
        assertEquals(List.of("_PICKAXE"), y.getStringList("enchants.autosmelt.items"));
        assertEquals(List.of("_SWORD"), y.getStringList("enchants.farmer.items"));
        assertEquals("books in chests are off", false, y.get("loot.enabled"));
        assertNull(y.getConfigurationSection("loot.tables"));
    }

    @Test
    public void aLevelTakesTheRestFromItsEnchantment() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                enchants:
                  farmer:
                    steps: [1, 2, 3]
                    chances: {raise: 50, keep: 30, lower: 20}
                    levels: {2: {raise: 0}}
                """);
        Registry r = new Registry();
        r.load(y.getConfigurationSection("enchants"), new ArrayList<>(), k -> null);
        assertArrayEquals(new int[] {0, 60, 40}, r.get("farmer").percent(2));
        assertArrayEquals(new int[] {50, 30, 20}, r.get("farmer").percent(3));
    }

    @Test
    public void mistakes() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                enchants:
                  drill:
                    steps: [3, 5, 4, x]
                    levels: {5: {raise: 0, keep: 1, lower: 1}, nope: {}}
                  magnet:
                    enabled: false
                    steps: [1, 2]
                  invented:
                    steps: [1]
                  farmer:
                    steps: []
                """);
        List<String> problems = new ArrayList<>();
        Registry r = new Registry();
        r.load(y.getConfigurationSection("enchants"), problems, k -> null);
        assertEquals(List.of("drill"), r.ids());
        assertEquals(List.of(3, 5), r.get("drill").steps());
        assertArrayEquals(new int[] {0, 50, 50}, r.get("drill").percent(5));
        assertNull(r.get("magnet"));
        assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.contains("\"4\"")) && problems.stream().anyMatch(p -> p.contains("\"x\""))
                && problems.stream().anyMatch(p -> p.contains("invented")) && problems.stream().anyMatch(p -> p.contains("farmer"))
                && problems.stream().anyMatch(p -> p.contains("nope")));
    }
}
