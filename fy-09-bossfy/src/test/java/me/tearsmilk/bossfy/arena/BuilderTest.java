package me.tearsmilk.bossfy.arena;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The plan of the ready-made arena in every style, and the file with the terrain under it. */
public class BuilderTest {

    private static final int R = Builder.RADIUS;

    @Test
    public void theBoxHoldsTheHallAndEveryBlockIsKnown() {
        Cuboid box = Builder.box(new Location(null, 100, 64, -40));
        assertTrue(box.maxX - box.minX + 1 <= 128);
        for (Style s : Style.values()) {
            for (int dx = -R - 3; dx <= R + 3; dx++) {
                for (int dz = -R - 3; dz <= R + 3; dz++) {
                    for (int dy = -Builder.DEPTH; dy <= Builder.HEIGHT; dy++) {
                        String m = Builder.look(s, dx, dy, dz);
                        if (m != null) {
                            String[] names = m.split("\\|");
                            Material old = Material.matchMaterial(names[names.length - 1]); // this is 1.16.5
                            assertNotNull(m, old);
                            assertTrue(m, old.isBlock() && !old.hasGravity());
                            assertTrue(Math.abs(dx) <= R && Math.abs(dz) <= R && box.contains(100 + dx, 64 + dy, -40 + dz, 0));
                        }
                    }
                }
            }
        }
    }

    /** The same shape, clearly different blocks. */
    @Test
    public void theStylesDifferOnlyInTheirBlocks() {
        Set<String> floors = new HashSet<>();
        Set<String> walls = new HashSet<>();
        for (Style s : Style.values()) {
            floors.add(s.floor);
            walls.add(s.wall);
            for (int dx = -R; dx <= R; dx++) {
                for (int dz = -R; dz <= R; dz++) {
                    for (int dy = -Builder.DEPTH; dy <= Builder.HEIGHT; dy++) {
                        assertEquals("AIR".equals(Builder.look(s, dx, dy, dz)), "AIR".equals(Builder.look(Style.CLASSIC, dx, dy, dz)));
                    }
                }
            }
            assertEquals(s, Style.of(s.id().toUpperCase()));
        }
        assertEquals(3, floors.size());
        assertEquals(3, walls.size());
        assertNull(Style.of("pink"));
        assertNull(Style.of(null));
        assertNotNull(Style.of("random"));
    }

    /** Nobody appears in a pillar or in the wall, and the way to the middle is free. */
    @Test
    public void entriesAreFreeAndLookAtTheMiddle() {
        List<Spot> entries = Builder.entries(0, 64, 0);
        assertEquals(8, entries.size());
        for (Spot s : entries) {
            double far = Math.hypot(s.x - 0.5, s.z - 0.5);
            for (double d = far + 1; d >= 0; d -= 0.25) {
                for (double side : new double[] {-0.4, 0, 0.4}) {
                    double x = (s.x - 0.5) / far;
                    double z = (s.z - 0.5) / far;
                    int bx = (int) Math.floor(0.5 + x * d - z * side);
                    int bz = (int) Math.floor(0.5 + z * d + x * side);
                    for (int dy = 0; dy < 3; dy++) {
                        assertEquals("AIR", Builder.look(Style.CLASSIC, bx, dy, bz));
                    }
                    assertNotEquals("AIR", Builder.look(Style.CLASSIC, bx, -1, bz));
                }
            }
            double yaw = Math.toRadians(s.yaw);
            assertEquals(1, (-Math.sin(yaw) * (0.5 - s.x) + Math.cos(yaw) * (0.5 - s.z)) / far, 1e-3);
        }
    }

    @Test
    public void onlyTheGatesLeadThroughTheWallAndTheFloorIsLit() {
        List<int[]> lamps = new ArrayList<>();
        int lights = 0;
        Set<String> outside = new HashSet<>();
        for (int dx = -R - 1; dx <= R + 1; dx++) {
            for (int dz = -R - 1; dz <= R + 1; dz++) {
                if ("LANTERN".equals(Builder.look(Style.CLASSIC, dx, Builder.WALL + 1, dz))) {
                    lights++;
                    assertEquals(Style.CLASSIC.wall, Builder.look(Style.CLASSIC, dx, Builder.WALL, dz)); // stands on a whole block
                }
                if (Style.CLASSIC.lamp.equals(Builder.look(Style.CLASSIC, dx, -1, dz))) {
                    lamps.add(new int[] {dx, dz});
                }
            }
        }
        assertEquals(24, lights);
        // walk from the middle: the border of the hall is met in the gates only
        List<int[]> queue = new ArrayList<>(Collections.singletonList(new int[] {0, 0}));
        Set<String> seen = new HashSet<>(Collections.singleton("0 0"));
        for (int i = 0; i < queue.size(); i++) {
            int[] c = queue.get(i);
            int best = 0;
            for (int[] l : lamps) {
                best = Math.max(best, 14 - Math.abs(l[0] - c[0]) - Math.abs(l[1] - c[1]));
            }
            assertTrue("dark at " + c[0] + " " + c[1], best > 0);
            for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + side[0];
                int z = c[1] + side[1];
                String m = Builder.look(Style.CLASSIC, x, 0, z);
                if (m == null) {
                    assertTrue("a hole in the wall at " + x + " " + z, Math.min(Math.abs(x), Math.abs(z)) <= 2);
                    outside.add(Integer.signum(Math.abs(x) > 2 ? x : 0) + " " + Integer.signum(Math.abs(z) > 2 ? z : 0));
                } else if (m.equals("AIR") && seen.add(x + " " + z)) {
                    queue.add(new int[] {x, z});
                }
            }
        }
        assertEquals(4, outside.size());
    }

    private static Map<String, String> cells(Builder.Job job) {
        Map<String, String> out = new LinkedHashMap<>();
        job.chunks.forEach((k, l) -> {
            List<Builder.Cell> sorted = new ArrayList<>(l);
            sorted.sort((a, b) -> Integer.compare(a.y, b.y)); // the order of the work: after a crash it must be the same
            sorted.forEach(c -> out.put(k + " " + c.x + " " + c.y + " " + c.z, c.original + ">" + c.placed));
        });
        return out;
    }

    @Test
    public void theTerrainComesBackFromItsFile() throws Exception {
        Builder.Job job = new Builder.Job("main", "world");
        Builder.plan(job, Style.ABYSS, -1003, 70, 517, 0, 98, m -> "minecraft:" + m.toLowerCase() + "[a=b,c=d]");
        job.chunks.values().forEach(l -> l.removeIf(c -> !c.found(c.y < 75 + (c.x + c.z & 7) ? "minecraft:dirt"
                : c.y % 9 == 0 ? "minecraft:oak_leaves[distance=1,persistent=false]" : "minecraft:air")));
        assertTrue(job.chunks.values().stream().allMatch(l -> l.stream().allMatch(c -> c.y >= 60 && c.y <= 98)));
        job.chunks.values().iterator().next().removeIf(c -> c.y == 80); // given to another arena
        YamlConfiguration yaml = new YamlConfiguration();
        Map<String, Integer> palette = new LinkedHashMap<>();
        List<String> columns = new ArrayList<>();
        job.chunks.values().forEach(l -> Builder.columns(l, palette, columns));
        yaml.set("palette", new ArrayList<>(palette.keySet()));
        yaml.set("columns", columns);
        String text = yaml.saveToString();
        assertTrue("size " + text.length(), text.length() < 700_000);
        YamlConfiguration back = new YamlConfiguration();
        back.loadFromString(text);
        Builder.Job read = new Builder.Job("main", "world");
        Builder.read(back, read);
        Map<String, String> was = cells(job);
        Map<String, String> now = cells(read);
        assertEquals(was, now);
        assertEquals("the box is that of the hall", -1003 - R, read.box.minX);
        assertTrue(now.containsValue("minecraft:oak_leaves[distance=1,persistent=false]>minecraft:oak_leaves[distance=1,persistent=true]"));
        for (long k : job.chunks.keySet()) { // and in the same order in every chunk
            String start = k + " ";
            assertEquals(order(was, start), order(now, start));
        }
    }

    private static List<String> order(Map<String, String> cells, String start) {
        List<String> out = new ArrayList<>();
        cells.keySet().forEach(k -> {
            if (k.startsWith(start)) {
                out.add(k);
            }
        });
        return out;
    }

    /** Arenas built by an earlier version. */
    @Test
    public void filesWithALineForEachBlockAreRead() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("palette: ['minecraft:dirt', 'minecraft:blackstone']\ncells:\n- -17 64 3 0 1\n- -17 65 3 1 0\n");
        Builder.Job job = new Builder.Job("old", "world");
        Builder.read(yaml, job);
        assertEquals("[minecraft:dirt>minecraft:blackstone, minecraft:blackstone>minecraft:dirt]", cells(job).values().toString());
        assertEquals(65, job.box.maxY);
    }
}
