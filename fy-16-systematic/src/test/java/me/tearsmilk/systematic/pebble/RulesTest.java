package me.tearsmilk.systematic.pebble;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RulesTest {

    @Test
    public void onlyPlainChests() {
        for (String ok : ("CHEST TRAPPED_CHEST BARREL COPPER_CHEST EXPOSED_COPPER_CHEST WEATHERED_COPPER_CHEST OXIDIZED_COPPER_CHEST WAXED_COPPER_CHEST WAXED_EXPOSED_COPPER_CHEST "
                + "WAXED_WEATHERED_COPPER_CHEST WAXED_OXIDIZED_COPPER_CHEST").split(" ")) {
            assertTrue(ok, Places.block(ok));
        }
        for (String no : ("ENDER_CHEST SHULKER_BOX WHITE_SHULKER_BOX HOPPER DISPENSER DROPPER CRAFTER FURNACE BLAST_FURNACE SMOKER BREWING_STAND DECORATED_POT CHISELED_BOOKSHELF OAK_SHELF "
                + "JUKEBOX LECTERN AIR CHEST_MINECART OAK_CHEST_BOAT").split(" ")) {
            assertFalse(no, Places.block(no));
        }
    }

    @Test
    public void theLootOfTheJar() {
        List<String> problems = new ArrayList<>();
        LootRules rules = new LootRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/mechanics/pebbles.yml")).getConfigurationSection("loot"), problems);
        assertEquals("[]", problems.toString());
        Random random = new Random(5);
        int[] chests = new int[4];
        int[] pebbles = new int[4];
        String[] tables = {"chests/village/village_mason", "chests/simple_dungeon", "chests/bastion_treasure", "chests/something_new"};
        for (int t = 0; t < 4; t++) {
            for (int i = 0; i < 20_000; i++) {
                int n = rules.roll(tables[t], random);
                chests[t] += n > 0 ? 1 : 0;
                pebbles[t] += n;
            }
        }
        assertEquals(0.12, chests[0] / 20000.0, 0.01);
        assertEquals(0.40, chests[1] / 20000.0, 0.012);
        assertEquals(0.80, chests[2] / 20000.0, 0.01);
        assertEquals("other", 0.15, chests[3] / 20000.0, 0.01);
        assertEquals("1-3", 2.0, pebbles[1] / (double) chests[1], 0.05);
        assertEquals("3-7", 5.0, pebbles[2] / (double) chests[2], 0.05);
        assertTrue("rarer gives more: " + Arrays.toString(pebbles), pebbles[2] > 4 * pebbles[1] && pebbles[1] > 4 * pebbles[0]);
        for (int i = 0; i < 1000; i++) {
            assertEquals("a dispenser is no place for them", 0, rules.roll("chests/jungle_temple_dispenser", random));
        }
    }

    @Test
    public void onlyChestsOfTheGame() {
        assertTrue(LootRules.chest("minecraft", "chests/simple_dungeon"));
        assertTrue(LootRules.chest("minecraft", "chests/trial_chambers/reward_ominous"));
        assertFalse(LootRules.chest("other", "chests/simple_dungeon"));
        assertFalse(LootRules.chest("minecraft", "entities/zombie"));
        assertFalse(LootRules.chest("minecraft", "gameplay/fishing"));
    }

    @Test
    public void mistakesInTheFile() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("a: {chance: 200, amount: 1}\nb: {chance: 5, amount: 3-1}\nc: {chance: 5, amount: 1-65}\nd: 7\ne: {amount: 1}\nf: {chance: 100, amount: 64}\n");
        List<String> problems = new ArrayList<>();
        LootRules rules = new LootRules(y, problems);
        assertEquals(problems.toString(), 5, problems.size());
        assertEquals(64, rules.roll("chests/f", new Random()));
        assertEquals("nothing for what is wrong", 0, rules.roll("chests/a", new Random()));
    }
}
