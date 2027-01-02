package me.tearsmilk.enchantfy.effects;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EffectsTest {

    @Test
    public void squares() {
        assertEquals(8, Area.offsets(BlockFace.UP, 3).size());
        assertEquals(24, Area.offsets(BlockFace.NORTH, 5).size());
        assertEquals(48, Area.offsets(BlockFace.EAST, 7).size());
        assertEquals(0, Area.offsets(BlockFace.UP, 1).size());
        for (BlockFace plane : new BlockFace[] {BlockFace.UP, BlockFace.NORTH, BlockFace.EAST}) {
            Set<String> seen = new HashSet<>();
            for (int[] o : Area.offsets(plane, 7)) {
                assertTrue("no middle", o[0] != 0 || o[1] != 0 || o[2] != 0);
                assertTrue("inside", Math.abs(o[0]) <= 3 && Math.abs(o[1]) <= 3 && Math.abs(o[2]) <= 3);
                assertTrue("once", seen.add(o[0] + "," + o[1] + "," + o[2]));
                int flat = plane == BlockFace.UP ? o[1] : plane == BlockFace.NORTH ? o[2] : o[0];
                assertEquals("flat", 0, flat);
            }
        }
        // nearest first: the first ring is the 3x3
        for (int[] o : Area.offsets(BlockFace.UP, 7).subList(0, 8)) {
            assertTrue(Math.abs(o[0]) <= 1 && Math.abs(o[2]) <= 1);
        }
    }

    @Test
    public void planes() {
        assertEquals(BlockFace.UP, Area.face(BlockFace.DOWN, 0, 0));
        assertEquals(BlockFace.NORTH, Area.face(BlockFace.SOUTH, 80, 0));
        assertEquals(BlockFace.EAST, Area.face(BlockFace.WEST, 0, 0));
        assertEquals(BlockFace.UP, Area.face(null, 60, 0));
        assertEquals(BlockFace.UP, Area.face(null, -90, 0));
        assertEquals(BlockFace.NORTH, Area.face(null, 10, 0));    // looking south
        assertEquals(BlockFace.NORTH, Area.face(null, 10, 180));  // north
        assertEquals(BlockFace.EAST, Area.face(null, 10, 90));    // west
        assertEquals(BlockFace.EAST, Area.face(null, 10, -90));   // east
    }

    @Test
    public void experience() {
        assertEquals(2, Xp.round(2.3, () -> 0.5));
        assertEquals(3, Xp.round(2.3, () -> 0.1));
        assertEquals(0, Xp.round(0, () -> 0));
        assertEquals(10, Xp.farmer(5, 5, 20, () -> 0.9));   // +100%
        assertEquals(15, Xp.farmer(5, 10, 20, () -> 0.9));  // +200%
        assertEquals(5, Xp.farmer(5, 0, 20, () -> 0.9));
        assertEquals(0, Xp.farmer(0, 10, 20, () -> 0));
        assertEquals(6, Xp.farmer(5, 1, 20, () -> 0.9));
        assertEquals(1, Xp.farmer(1, 1, 20, () -> 0.5));    // 1.2 -> 1 or 2
        assertEquals(2, Xp.farmer(1, 1, 20, () -> 0.1));
    }

    @Test
    public void spawnProtectionIsASquare() {
        assertTrue(Area.inside(16, -16, 16));
        assertFalse(Area.inside(17, 0, 16));
        assertFalse(Area.inside(0, -17, 16));
        assertFalse("switched off", Area.inside(0, 0, 0));
    }

    @Test
    public void magnetRadius() {
        assertEquals(4, Effects.radius(List.of(4, 8), List.of(1, 2), 1), 0);
        assertEquals(8, Effects.radius(List.of(4, 8), List.of(1, 2), 2), 0);
        assertEquals(4, Effects.radius(List.of(4), List.of(1, 2), 2), 0);
        assertEquals(5, Effects.radius(List.of(), List.of(1, 2), 2), 0);
    }

    /** Material.matchMaterial needs a server. */
    private static Material item(String n) {
        try {
            return Material.valueOf(n);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Test
    public void smeltingTable() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        List<String> problems = new ArrayList<>();
        Smelting s = Smelting.of(y.getConfigurationSection("enchants.autosmelt"), problems, EffectsTest::item);
        assertEquals(List.of(), problems);
        assertEquals(Material.IRON_INGOT, s.get(Material.RAW_IRON).to());
        assertEquals(0.7, s.get(Material.RAW_IRON).xp(), 1e-9);
        assertEquals(Material.NETHERITE_SCRAP, s.get(Material.ANCIENT_DEBRIS).to());
        assertNull(s.get(Material.COBBLESTONE));
        assertTrue(s.source(Material.IRON_ORE) && s.source(Material.DEEPSLATE_GOLD_ORE) && s.source(Material.ANCIENT_DEBRIS));
        for (Material m : List.of(Material.BARREL, Material.CHEST, Material.HOPPER, Material.DECORATED_POT, Material.STONE, Material.RAW_IRON_BLOCK)) {
            assertFalse("what falls out of " + m + " does not melt", s.source(m));
        }
        assertEquals(Smelting.of(null, problems).all(), s.all());

        YamlConfiguration own = new YamlConfiguration();
        own.set("smelt.cobblestone", "STONE");
        own.set("smelt.SAND.to", "GLASS");
        own.set("smelt.SAND.xp", 0.1);
        own.set("smelt.NOPE.to", "IRON_INGOT");
        Smelting o = Smelting.of(own, problems, EffectsTest::item);
        assertEquals(Material.STONE, o.get(Material.COBBLESTONE).to());
        assertEquals(0.1, o.get(Material.SAND).xp(), 1e-9);
        assertNull(o.get(Material.RAW_IRON));
        assertEquals(1, problems.size());
    }
}
