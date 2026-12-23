package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.util.Weighted;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LogicTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void arrowPointsWhereThePlayerHasToTurn() {
        assertEquals(0, Guide.arrow(0, 10, 0));    // yaw 0 looks to +z
        assertEquals(4, Guide.arrow(0, -10, 0));
        assertEquals(6, Guide.arrow(10, 0, 0));    // +x is on the left when looking to +z
        assertEquals(2, Guide.arrow(-10, 0, 0));
        assertEquals(0, Guide.arrow(10, 0, -90));  // yaw -90 looks to +x
        assertEquals(0, Guide.arrow(10, 0, 270));
        assertEquals(1, Guide.arrow(-10, 10, 0));
    }

    @Test
    public void ranges() {
        assertArrayEquals(new double[] {1, 3}, TypeRegistry.range("1-3", 1), 0);
        assertArrayEquals(new double[] {2, 2}, TypeRegistry.range(" 2 ", 1), 0);
        assertArrayEquals(new double[] {1, 5}, TypeRegistry.range("5 - 1", 1), 0);
        assertArrayEquals(new double[] {1, 1}, TypeRegistry.range("many", 1), 0);
    }

    @Test
    public void namePatterns() {
        List<String> p = Arrays.asList("*TORCH*", "*DOOR", "STRUCTURE*", "TNT");
        assertTrue(Terrain.matches(p, "REDSTONE_WALL_TORCH"));
        assertTrue(Terrain.matches(p, "OAK_TRAPDOOR"));
        assertTrue(Terrain.matches(p, "STRUCTURE_VOID"));
        assertTrue(Terrain.matches(p, "TNT"));
        assertFalse(Terrain.matches(p, "STONE"));
        assertFalse(Terrain.matches(p, "TNT_MINECART"));
    }

    @Test
    public void cellKeysAreUniqueAlsoBelowZero() {
        Set<Long> keys = new HashSet<>();
        int n = 0;
        for (int x : new int[] {-29999999, -17, -1, 0, 1, 16, 29999999}) {
            for (int z : new int[] {-29999999, -17, -1, 0, 1, 16, 29999999}) {
                for (int y : new int[] {-64, -1, 0, 63, 319}) {
                    keys.add(Cell.key(x, y, z));
                    n++;
                }
            }
        }
        assertEquals(n, keys.size());
    }

    @Test
    public void weightsAreRespected() {
        Weighted<String> w = new Weighted<String>().add("a", 3).add("never", 0).add("b", 1);
        Random r = new Random(1);
        int a = 0;
        for (int i = 0; i < 10000; i++) {
            String s = w.pick(r);
            assertFalse(s.equals("never"));
            a += s.equals("a") ? 1 : 0;
        }
        assertEquals(7500, a, 200);
    }

    @Test
    public void journalSurvivesTheDisk() throws Exception {
        Cell low = new Cell(-1, -5, 20, "minecraft:air", Cell.Kind.AIR);
        low.original = "minecraft:tall_grass[half=lower]";
        Cell high = new Cell(-17, 90, 20, "minecraft:stone", Cell.Kind.SHELL);
        high.original = "minecraft:sand";
        Journal j = new Journal("abc", "world", UUID.randomUUID(), Arrays.asList(high, low));
        j.restoredAt = 42;
        File f = folder.newFile("abc.yml");
        Files.write(f.toPath(), j.write().getBytes(StandardCharsets.UTF_8));
        Journal back = Journal.read(f);
        assertEquals("abc", back.id);
        assertEquals(42, back.restoredAt);
        assertEquals(j.worldId, back.worldId);
        assertEquals(2, back.chunks.size());
        Cell c = back.chunks.get(Journal.chunk(-1, 1)).get(0);
        assertEquals("minecraft:tall_grass[half=lower]", c.original);
        assertEquals(-5, c.y);
        assertEquals(-2, Journal.chunkX(Journal.chunk(-2, -3)));
        assertEquals(-3, Journal.chunkZ(Journal.chunk(-2, -3)));
    }

    @Test
    public void blocksOfOlderVersionsAreFound() {
        assertEquals("minecraft:short_grass", BlockNames.renamed("minecraft:grass"));
        assertEquals("minecraft:iron_chain[axis=y,waterlogged=false]", BlockNames.renamed("minecraft:chain[axis=y,waterlogged=false]"));
        assertEquals("minecraft:water_cauldron[level=2]", BlockNames.renamed("minecraft:cauldron[level=2]"));
        assertEquals("minecraft:cauldron", BlockNames.renamed("minecraft:cauldron[level=0]"));
        assertNull(BlockNames.renamed("minecraft:grass_block[snowy=false]"));
        assertNull(BlockNames.renamed("minecraft:stone"));
    }

    private static Loot money(ConfigurationSection s) {
        Loot loot = new Loot();
        double[] rolls = TypeRegistry.range(s.getString("rolls"), 1);
        loot.rollsMin = (int) rolls[0];
        loot.rollsMax = (int) rolls[1];
        loot.chance = s.getDouble("chance", 100);
        for (Map<?, ?> m : s.getMapList("items")) {
            Loot.Entry e = new Loot.Entry();
            double[] range = TypeRegistry.range(m.containsKey("money") ? m.get("money").toString() : "0", 0);
            e.moneyMin = range[0];
            e.moneyMax = range[1];
            loot.entries.add(e, ((Number) m.get("weight")).doubleValue());
        }
        return loot;
    }

    /** Buying a meteorite must never be a way to print money. */
    @Test
    public void bundledTypesReturnLessMoneyThanTheyCost() {
        ConfigurationSection types = YamlConfiguration.loadConfiguration(new File("src/main/resources/types.yml")).getConfigurationSection("types");
        assertEquals(13, types.getKeys(false).size());
        for (String id : types.getKeys(false)) {
            ConfigurationSection s = types.getConfigurationSection(id);
            MeteorType t = new MeteorType(id);
            t.size = s.getInt("size");
            t.veins = s.getDouble("veins");
            t.crumble = s.getInt("crumble");
            t.shapes = s.getStringList("shapes");
            assertTrue(id, Form.SHAPES.containsAll(t.shapes) && !t.shapes.isEmpty());
            t.shellLoot = money(s.getConfigurationSection("loot.shell"));
            t.coreLoot = money(s.getConfigurationSection("loot.core"));
            double back = Form.expectedMoney(t, "default");
            double price = s.getDouble("shop.price");
            assertTrue(id + " returns " + back + " of " + price, back > 0 && back < price * 0.4);
            assertEquals(0, Form.expectedMoney(t, "playerpoints"), 0);
        }
    }
}
