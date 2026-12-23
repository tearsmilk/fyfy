package me.tearsmilk.volcanofy.terrain;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanTest {

    /** Hills with trees and a chest here and there. */
    static final class Hills implements Land {
        final Noise n = new Noise(77);
        final double steep;
        final Set<String> chests = new HashSet<>();

        Hills(double steep) {
            this.steep = steep;
        }

        @Override
        public int ground(int x, int z) {
            return (int) Math.round((n.fractal(x / 20.0, z / 20.0) - n.fractal(0, 0)) * steep);
        }

        @Override
        public int top(int x, int z) {
            return ground(x, z) + (Math.floorMod(x * 7 + z * 13, 11) == 0 ? 6 : 1);
        }

        @Override
        public Kind at(int x, int y, int z) {
            if (chests.contains(x + " " + y + " " + z)) {
                return Kind.KEEP;
            }
            int g = ground(x, z);
            return y <= g ? Kind.SOLID : y <= top(x, z) ? Kind.PLANT : Kind.AIR;
        }
    }

    private static Plan.Style style() {
        Plan.Style s = new Plan.Style();
        for (Role r : Role.values()) {
            s.look.put(r, Mix.of(Collections.singletonList(r.name())));
        }
        s.spikes = 8;
        s.spikeHeight = 6;
        return s;
    }

    /** The shortest walk from a column over the cooled crust to the foot, steps up of one block at most; null when there is none. */
    private static java.util.List<Integer> walk(Plan p, int radius, int start, int closed) {
        int side = 2 * p.reach + 1;
        int[] from = new int[p.surface.length];
        java.util.Arrays.fill(from, -2);
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        queue.add(start);
        from[start] = -1;
        while (!queue.isEmpty()) {
            int i = queue.poll();
            int dx = i / side - p.reach;
            int dz = i % side - p.reach;
            if (Math.hypot(dx, dz) > radius + 1 && p.surface[i] == p.ground[i]) {
                java.util.List<Integer> way = new java.util.ArrayList<>();
                for (int k = i; k >= 0; k = from[k]) {
                    way.add(k);
                }
                return way;
            }
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (Math.abs(dx + d[0]) <= p.reach && Math.abs(dz + d[1]) <= p.reach) {
                    int n = p.column(dx + d[0], dz + d[1]);
                    if (n != closed && from[n] == -2 && p.surface[n] != Land.NO_GROUND && p.surface[n] <= p.surface[i] + 1) {
                        from[n] = i;
                        queue.add(n);
                    }
                }
            }
        }
        return null;
    }

    /** Null, or why somebody in a crater of this mountain has less than two separate ways out. */
    static String trap(Plan p, int radius) {
        Set<Integer> starts = new HashSet<>();
        for (int[] v : p.vents) {
            starts.add(p.column(v[0], v[2]));
        }
        for (int i = 0; i < p.lava.length; i += 3) {
            if (p.lava[i] != Land.NO_GROUND) {
                starts.add(i);
            }
        }
        for (int start : starts) {
            java.util.List<Integer> way = walk(p, radius, start, -1);
            if (way == null) {
                return "no way out";
            }
            for (int i : way) { // two separate ways: no single place on this one may be able to close it
                if (i != start && p.lava[i] == Land.NO_GROUND && walk(p, radius, start, i) == null) {
                    return "only one way out";
                }
            }
        }
        return null;
    }

    @Test
    public void nobodyIsTrappedInACrater() {
        for (Shape s : Shape.values()) {
            for (long seed = 1; seed <= 40; seed++) {
                int radius = 8 + (int) (seed % 20);
                Form f = new Form(s, radius, radius, 5, 0.18 + seed % 4 * 0.04, 1, seed);
                org.junit.Assert.assertNull(s + " " + seed, trap(new Plan(f, style(), new Hills(seed % 3 * 3), seed), radius));
            }
        }
    }

    private interface Check {
        void of(Shape shape, Form f, Plan p, Hills land);
    }

    private static void all(Check c) {
        for (Shape s : Shape.values()) {
            for (long seed = 1; seed <= 6; seed++) {
                int radius = 8 + (int) (seed * 2);
                Form f = new Form(s, radius, radius, 5, 0.25, 1, seed);
                Hills land = new Hills(seed % 3 * 4);
                c.of(s, f, new Plan(f, style(), land, seed), land);
            }
        }
    }

    @Test
    public void staysInsideItsSize() {
        all((s, f, p, land) -> {
            for (int i = 0; i < p.count; i++) {
                assertTrue(s + " height", p.y[i] <= f.height + 8);
                double r = Math.hypot(p.x[i], p.z[i]);
                assertTrue(s + " radius " + r, r <= f.reach + 1.5);
            }
            assertTrue(s + " is a mountain: " + p.maxY, p.maxY >= f.height * 0.8);
            assertTrue(s + " cells " + p.count, p.count > f.radius * f.radius);
        });
    }

    @Test
    public void everyCellOnce() {
        all((s, f, p, land) -> {
            Set<Long> seen = new HashSet<>();
            for (int i = 0; i < p.count; i++) {
                assertTrue(seen.add(LandScan.key(p.x[i], p.y[i], p.z[i])));
            }
        });
    }

    /** Lava is still water here: it must never stand next to open air at its own height. */
    @Test
    public void lakesDoNotLeak() {
        all((s, f, p, land) -> {
            int lakes = 0;
            for (int dx = 1 - f.reach; dx < f.reach; dx++) {
                for (int dz = 1 - f.reach; dz < f.reach; dz++) {
                    int l = p.lava[p.column(dx, dz)];
                    if (l == Land.NO_GROUND) {
                        continue;
                    }
                    lakes++;
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        assertTrue(s + " wall", p.surface[p.column(dx + d[0], dz + d[1])] >= l);
                    }
                }
            }
            assertTrue(s + " has a lake: " + lakes, lakes >= 4);
        });
    }

    /** At no moment of the growth a block of a column hangs over a hole. */
    @Test
    public void growsFromBelow() {
        all((s, f, p, land) -> {
            Map<Integer, Integer> top = new HashMap<>();
            for (int i = 0; i < p.count; i++) {
                if (p.role[i] == Role.CLEAR.ordinal() || i > 0 && p.when[i] < p.when[i - 1]) {
                    assertTrue("order", i == 0 || p.when[i] >= p.when[i - 1]);
                    continue;
                }
                int c = p.column(p.x[i], p.z[i]);
                int below = top.getOrDefault(c, p.ground[c]);
                assertTrue(s + " gap at " + p.x[i] + " " + p.y[i] + " " + p.z[i] + " over " + below, p.y[i] <= below + 1);
                top.put(c, Math.max(below, p.y[i]));
            }
            for (int c = 0; c < p.surface.length; c++) {
                assertEquals(s + " surface", (long) p.surface[c], (long) top.getOrDefault(c, p.ground[c]));
            }
        });
    }

    /** Trees over the slopes and over the burnt ground do not stay in the air. */
    @Test
    public void nothingFloatsOverTheMountain() {
        all((s, f, p, land) -> {
            Set<Long> cells = new HashSet<>();
            for (int i = 0; i < p.count; i++) {
                cells.add(LandScan.key(p.x[i], p.y[i], p.z[i]));
            }
            for (int dx = -f.radius; dx <= f.radius; dx++) {
                for (int dz = -f.radius; dz <= f.radius; dz++) {
                    int surface = p.surface[p.column(dx, dz)];
                    if (surface > p.ground[p.column(dx, dz)]) {
                        for (int y = surface + 1; y <= land.top(dx, dz); y++) {
                            assertTrue(s + " plant", cells.contains(LandScan.key(dx, y, dz)));
                        }
                    }
                }
            }
        });
    }

    @Test
    public void chestsAreLeftAlone() {
        for (Shape s : Shape.values()) {
            Hills land = new Hills(4);
            for (int[] c : new int[][]{{0, 0}, {5, 5}, {-9, 3}, {12, -4}, {-15, -12}}) {
                land.chests.add(c[0] + " " + (land.ground(c[0], c[1]) + 1) + " " + c[1]);
            }
            Plan p = new Plan(new Form(s, 16, 16, 5, 0.25, 1, 3), style(), land, 3);
            for (int i = 0; i < p.count; i++) {
                assertFalse(s + " chest", land.chests.contains(p.x[i] + " " + p.y[i] + " " + p.z[i]));
                if (p.y[i] <= p.ground[p.column(p.x[i], p.z[i])]) {
                    assertFalse(s + " ground of a chest", land.chests.contains(p.x[i] + " " + (p.y[i] + 1) + " " + p.z[i]));
                }
            }
        }
    }

    @Test
    public void streamsRunFromTheRimToTheFoot() {
        for (Shape s : Shape.values()) {
            int streams = 0;
            for (long seed = 1; seed <= 10; seed++) {
                Form f = new Form(s, 20, 18, 5, 0.25, 1, seed);
                Plan p = new Plan(f, style(), new Hills(3), seed);
                streams += p.streams.size();
                for (List<int[]> way : p.streams) {
                    int[] first = way.get(0);
                    int[] last = way.get(way.size() - 1);
                    assertTrue(s + " downhill " + first[1] + " -> " + last[1], last[1] < first[1]);
                    for (int i = 0; i < way.size(); i++) {
                        int[] c = way.get(i);
                        assertEquals(s + " on the surface", p.surface[p.column(c[0], c[2])], c[1]);
                        if (i > 0) {
                            assertEquals(1, Math.abs(c[0] - way.get(i - 1)[0]) + Math.abs(c[2] - way.get(i - 1)[2]));
                        }
                    }
                }
            }
            assertTrue(s + " streams in 10 mountains: " + streams, streams >= 30);
        }
    }

    @Test
    public void sameSeedSameMountain() {
        for (Shape s : Shape.values()) {
            Plan a = new Plan(new Form(s, 18, 18, 5, 0.25, 1, 42), style(), new Hills(5), 42);
            Plan b = new Plan(new Form(s, 18, 18, 5, 0.25, 1, 42), style(), new Hills(5), 42);
            Plan c = new Plan(new Form(s, 18, 18, 5, 0.25, 1, 43), style(), new Hills(5), 43);
            assertArrayEquals(a.x, b.x);
            assertArrayEquals(a.y, b.y);
            assertArrayEquals(a.block, b.block);
            assertFalse(s + " differs with another seed", Arrays.equals(a.surface, c.surface));
        }
    }

    @Test
    public void aCliffAndTheVoidAreSurvived() {
        Land edge = new Land() {
            @Override
            public int ground(int dx, int dz) {
                return dx > 6 ? NO_GROUND : dx < -8 ? -30 : 0;
            }

            @Override
            public int top(int dx, int dz) {
                return dx > 6 ? NO_GROUND : ground(dx, dz);
            }

            @Override
            public Kind at(int dx, int dy, int dz) {
                return dx <= 6 && dy <= ground(dx, dz) ? Kind.SOLID : Kind.AIR;
            }
        };
        for (Shape s : Shape.values()) {
            Plan p = new Plan(new Form(s, 16, 16, 5, 0.25, 1, 5), style(), edge, 5);
            assertTrue(p.count > 0);
            for (int i = 0; i < p.count; i++) {
                assertTrue(p.x[i] <= 6 && p.x[i] >= -8);
            }
        }
    }

    @Test
    public void mixReadsWeights() {
        Mix m = Mix.of(Arrays.asList("basalt 3", "A|B", " magma_block 0,5 ", "", "STONE 0"));
        assertEquals(Arrays.asList("BASALT", "A|B", "MAGMA_BLOCK"), m.names());
        assertEquals("BASALT", m.pick(0));
        assertEquals("BASALT", m.pick(0.66));
        assertEquals("A|B", m.pick(0.7));
        assertEquals("MAGMA_BLOCK", m.pick(0.9999));
    }
}
