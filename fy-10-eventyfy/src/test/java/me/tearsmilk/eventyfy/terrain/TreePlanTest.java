package me.tearsmilk.eventyfy.terrain;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TreePlanTest {

    private static final int SEEDS = Integer.getInteger("tree.seeds", 2);
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Hills, trees, and on the wild one holes without ground and chests of somebody. */
    private static final class Hills implements Land {
        private final double slope;
        private final boolean wild;
        private final Noise noise;
        private final double middle;

        Hills(long seed, double slope, boolean wild) {
            this.slope = slope;
            this.wild = wild;
            this.noise = new Noise(seed);
            this.middle = noise.fractal(0, 0);
        }

        private int rock(int x, int z) {
            return (int) Math.round((noise.fractal(x / 22.0, z / 22.0) - middle) * slope);
        }

        @Override
        public int ground(int x, int z) {
            return wild && noise.white(x / 3, 9, z / 3) < 0.01 ? NO_GROUND : rock(x, z);
        }

        @Override
        public int top(int x, int z) {
            return ground(x, z) == NO_GROUND ? -1000 : rock(x, z) + (noise.white(x / 2, 5, z / 2) < 0.05 ? 5 : 0);
        }

        @Override
        public Kind at(int x, int y, int z) {
            if (wild && y == rock(x, z) + 1 && noise.white(x, 6, z) < 0.002) {
                return Kind.KEEP;
            }
            return y <= rock(x, z) ? Kind.SOLID : y <= top(x, z) ? Kind.PLANT : Kind.AIR;
        }
    }

    private static TreePlan.Style style(int size) {
        TreePlan.Style s = new TreePlan.Style();
        if (size == 1) {
            return s.scaled(0.5);
        }
        if (size == 2) {
            s.radius = 32;
            s.field = 20;
            s.hill = 16;
            s.tree = 32;
            s.presents = 80;
            s.decor = 2;
        } else if (size == 3) {
            s.radius = 16;
            s.field = 0;
            s.hill = 16;
            s.tree = 32;
            s.foot = 0;
        }
        return s;
    }

    private static long key(int x, int y, int z) {
        return (x + 512L) << 40 | (y + 512L) << 20 | z + 512L;
    }

    private interface Check {
        void run(String where, TreePlan.Style style, Land land, Plan plan, Map<Long, Role> cells, boolean wild);
    }

    private static final class Case {
        String where;
        TreePlan.Style style;
        Land land;
        Plan plan;
        Map<Long, Role> cells;
        boolean wild;
    }

    private static final List<Case> CASES = new ArrayList<>();

    @BeforeClass
    public static void build() {
        for (int seed = 0; seed < SEEDS; seed++) {
            for (double slope : new double[]{0, 3, 6, 10}) {
                for (int size = 0; size < 4; size++) {
                    Case c = new Case();
                    c.wild = (seed + size) % 2 == 1;
                    c.style = style(size);
                    c.land = new Hills(seed, slope, c.wild);
                    c.plan = TreePlan.of(c.style, c.land, seed * 7L + 1);
                    c.cells = new HashMap<>();
                    c.where = "seed " + seed + " slope " + slope + " size " + size + ": ";
                    for (int i = 0; i < c.plan.count; i++) {
                        assertNull(c.where + "a cell twice", c.cells.put(key(c.plan.x[i], c.plan.y[i], c.plan.z[i]), Role.values()[c.plan.role[i]]));
                    }
                    CASES.add(c);
                }
            }
        }
    }

    @AfterClass
    public static void forget() {
        CASES.clear();
    }

    private static void everywhere(Check check) {
        for (Case c : CASES) {
            check.run(c.where, c.style, c.land, c.plan, c.cells, c.wild);
        }
    }

    @Test
    public void takesNothingButPlantsAndTheTopOfTheGround() {
        everywhere((where, style, land, plan, cells, wild) -> {
            for (int i = 0; i < plan.count; i++) {
                int x = plan.x[i];
                int y = plan.y[i];
                int z = plan.z[i];
                Land.Kind k = land.at(x, y, z);
                assertTrue(where + k + " at " + x + " " + y + " " + z, k != Land.Kind.KEEP && (k != Land.Kind.SOLID || y == land.ground(x, z)));
                assertTrue(where + "outside at " + x + " " + y + " " + z, Math.abs(x) <= plan.reach && Math.abs(z) <= plan.reach && y <= TreePlan.height(style));
            }
        });
    }

    /** From the last present on foot to all others and out of the dome. */
    @Test
    public void everyPresentCanBeReachedOnFoot() {
        everywhere((where, style, land, plan, cells, wild) -> {
            assertTrue(where + "presents " + plan.spots.size(), plan.spots.size() > 5);
            int[] first = plan.spots.get(plan.spots.size() - 1);
            Set<Long> seen = new HashSet<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            queue.add(new int[]{first[0], first[2]});
            seen.add(key(first[0], 0, first[2]));
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                int h = plan.surface[plan.column(c[0], c[1])];
                for (int[] d : SIDES) {
                    int x = c[0] + d[0];
                    int z = c[1] + d[1];
                    if (Math.abs(x) > plan.reach || Math.abs(z) > plan.reach) {
                        continue;
                    }
                    int y = plan.surface[plan.column(x, z)];
                    if (y != Land.NO_GROUND && Math.abs(y - h) <= 1 && free(land, cells, x, y + 1, z) && free(land, cells, x, y + 2, z) && seen.add(key(x, 0, z))) {
                        queue.add(new int[]{x, z});
                    }
                }
            }
            assertTrue(where + "no room for the big present", wild || plan.roomy);
            for (int k = 0; k < plan.spots.size(); k++) {
                int[] s = plan.spots.get(k);
                assertTrue(where + "present " + k, seen.contains(key(s[0], 0, s[2])));
                assertEquals(where + "present " + k, Role.GIFT, cells.get(key(s[0], s[1], s[2])));
            }
            long in = plan.doors.stream().filter(d -> seen.contains(key(d[0], 0, d[2]))).count();
            assertTrue(where + "doors " + in, in > 0 && (wild || in == 4 || !gentle(land)));
        });
    }

    private static boolean gentle(Land land) {
        return ((Hills) land).slope <= 6;
    }

    private static boolean free(Land land, Map<Long, Role> cells, int x, int y, int z) {
        Role r = cells.get(key(x, y, z));
        return (r == null || r == Role.SNOW || r == Role.GIFT || r == Role.CLEAR) && land.at(x, y, z) != Land.Kind.SOLID;
    }

    /** Only the four entrances lead through the glass. */
    @Test
    public void theDomeHasNoHoles() {
        everywhere((where, style, land, plan, cells, wild) -> {
            if (wild) {
                return;
            }
            int r = style.radius + style.field;
            Set<Long> air = new HashSet<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            queue.add(plan.spots.get(plan.spots.size() - 1));
            while (!queue.isEmpty()) {
                int[] c = queue.poll();
                for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                    int x = c[0] + d[0];
                    int y = c[1] + d[1];
                    int z = c[2] + d[2];
                    if (Math.max(Math.abs(x), Math.abs(z)) >= r && Math.min(Math.abs(x), Math.abs(z)) <= 1) {
                        continue;
                    }
                    assertFalse(where + "a hole near " + x + " " + y + " " + z, x * x + z * z > (r + 1) * (r + 1) || y > plan.maxY);
                    if (y > plan.surface[plan.column(x, z)] && free(land, cells, x, y, z) && air.add(key(x, y, z))) {
                        queue.add(new int[]{x, y, z});
                    }
                }
            }
        });
    }

    @Test
    public void theSameSeedBuildsTheSame() {
        Plan a = TreePlan.of(style(0), new Hills(3, 5, true), 99);
        Plan b = TreePlan.of(style(0), new Hills(3, 5, true), 99);
        assertEquals(a.count, b.count);
        for (int i = 0; i < a.count; i++) {
            assertTrue(a.x[i] == b.x[i] && a.y[i] == b.y[i] && a.z[i] == b.z[i] && a.block[i] == b.block[i] && a.when[i] == b.when[i]);
        }
        assertEquals(a.palette, b.palette);
    }
}
