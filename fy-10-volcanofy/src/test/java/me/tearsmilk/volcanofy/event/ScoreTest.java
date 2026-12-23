package me.tearsmilk.volcanofy.event;

import org.bukkit.Material;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScoreTest {

    @Test
    public void theFirstOfEqualsIsTheOneWhoGotThereEarlier() throws Exception {
        Score s = new Score();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        s.loot(a, "A", 1);
        s.loot(b, "B", 2);
        Thread.sleep(2);
        assertEquals(2, s.loot(a, "A", 1));
        s.heart(c, "C");
        List<Score.Row> top = s.top();
        assertEquals("B", top.get(0).name);
        assertEquals("A", top.get(1).name);
        assertEquals("C", top.get(2).name);
        assertTrue(top.get(2).heart);
        assertEquals(1, s.loot(c, "C", 1));
        assertTrue(s.of(c).heart);
    }

    @Test
    public void arrowPointsTheWay() {
        assertEquals(0, Guide.arrow(0, 10, 0)); // yaw 0 looks to +z
        assertEquals(4, Guide.arrow(0, -10, 0));
        assertEquals(6, Guide.arrow(10, 0, 0)); // +x is on the left
        assertEquals(0, Guide.arrow(10, 0, -90));
    }

    @Test
    public void chunksCoverTheZoneOnceTheMiddleFirst() {
        List<int[]> all = Place.chunks(-3, 20, 20);
        assertEquals(-1, all.get(0)[0]);
        assertEquals(1, all.get(0)[1]);
        assertEquals(4 * 3, all.size()); // x -23..17 -> -2..1, z 0..40 -> 0..2
        assertEquals(all.size(), all.stream().map(c -> c[0] + " " + c[1]).distinct().count());
    }

    @Test
    public void treesAreNotGround() {
        for (Material m : new Material[] {Material.OAK_LOG, Material.OAK_LEAVES, Material.SNOW, Material.TALL_GRASS, Material.AIR}) {
            assertTrue(m.name(), Ground.overGround(m));
        }
        for (Material m : new Material[] {Material.GRASS_BLOCK, Material.STONE, Material.WATER, Material.OAK_PLANKS, Material.SAND}) {
            assertFalse(m.name(), Ground.overGround(m));
        }
    }
}
