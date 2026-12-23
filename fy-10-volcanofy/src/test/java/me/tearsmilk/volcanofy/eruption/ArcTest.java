package me.tearsmilk.volcanofy.eruption;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ArcTest {

    /** The rule of the game itself, tick by tick. */
    private static double[] fly(Arc a, int ticks) {
        double x = a.x, y = a.y, z = a.z, vx = a.vx, vy = a.vy, vz = a.vz, top = y;
        for (int i = 0; i < ticks; i++) {
            vy -= 0.04;
            x += vx;
            y += vy;
            z += vz;
            vx *= 0.98;
            vy *= 0.98;
            vz *= 0.98;
            top = Math.max(top, y);
        }
        return new double[] {x, y, z, top};
    }

    @Test
    public void landsExactlyWhereItWasAimed() {
        Random r = new Random(1);
        for (int i = 0; i < 5000; i++) {
            double tx = r.nextDouble() * 160 - 80, tz = r.nextDouble() * 160 - 80, ty = 100 - r.nextDouble() * 70 + 20;
            double rise = 4 + r.nextDouble() * 25;
            Arc a = Arc.between(3.5, 100, -7.5, 3.5 + tx, ty, -7.5 + tz, rise);
            double[] end = fly(a, a.ticks);
            assertEquals(3.5 + tx, end[0], 1e-6);
            assertEquals(ty, end[1], 1e-6);
            assertEquals(-7.5 + tz, end[2], 1e-6);
            assertTrue("flies up first: " + end[3], end[3] >= 100 + rise - 1.5);
            assertTrue("speed fits into the packet", Math.abs(a.vx) <= Arc.FASTEST && Math.abs(a.vy) <= Arc.FASTEST && Math.abs(a.vz) <= Arc.FASTEST);
            int mid = r.nextInt(a.ticks);
            double[] m = fly(a, mid);
            assertEquals(m[0], a.x(mid), 1e-6);
            assertEquals(m[1], a.y(mid), 1e-6);
            assertEquals(m[2], a.z(mid), 1e-6);
        }
    }

    @Test
    public void comesDownWhenItLands() {
        Arc a = Arc.between(0, 100, 0, 30, 64, 5, 12);
        assertTrue(a.y(a.ticks) < a.y(a.ticks - 1));
        assertTrue("no longer than a few seconds: " + a.ticks, a.ticks > 30 && a.ticks < 140);
    }

    @Test
    public void everySideAndDistanceGetsItsShare() {
        Random r = new Random(5);
        for (Scatter.Pattern p : Scatter.Pattern.values()) {
            List<Scatter.Aim> wave = Scatter.wave(p, 40, 100, r);
            assertEquals(40, wave.size());
            int[] sides = new int[8];
            int inner = 0;
            int last = 0;
            for (Scatter.Aim a : wave) {
                double turn = a.angle % (Math.PI * 2);
                sides[(int) (turn / (Math.PI / 4)) % 8]++;
                inner += Scatter.distance(20, 40, a.far) < Math.sqrt((20 * 20 + 40 * 40) / 2.0) ? 1 : 0;
                assertTrue(a.far >= 0 && a.far < 1 && a.delay >= last && a.delay <= 100);
                last = a.delay;
            }
            for (int s : sides) {
                assertTrue(p + " " + s, s >= 4 && s <= 6);
            }
            assertEquals(p.name(), 20, inner);
        }
    }

    @Test
    public void wavesShareEverything() {
        for (int total = 0; total < 60; total++) {
            for (int waves = 1; waves < 9; waves++) {
                int sum = 0;
                for (int w = 0; w < waves; w++) {
                    int n = Scatter.share(total, waves, w);
                    assertTrue(n == total / waves || n == total / waves + 1);
                    sum += n;
                }
                assertEquals(total, sum);
            }
        }
        assertEquals(50, Scatter.amount(10, 3, 100, 50));
        assertEquals(16, Scatter.amount(10, 3, 2, 50));
    }

    @Test
    public void lavaRunsDownAndAway() {
        Random r = new Random(9);
        for (int i = 0; i < 200; i++) {
            double angle = r.nextDouble() * Math.PI * 2;
            List<int[]> way = StreamPath.find((x, z) -> 64 + (int) Math.max(0, 20 - Math.hypot(x, z)), 0, 0, angle, 4, 28, r);
            Set<String> seen = new HashSet<>();
            int[] before = null;
            for (int[] c : way) {
                assertTrue(seen.add(c[0] + " " + c[2]));
                if (before != null) {
                    assertTrue(c[1] <= before[1]);
                    assertEquals(1, Math.abs(c[0] - before[0]) + Math.abs(c[2] - before[2]));
                }
                before = c;
            }
            assertNotNull(before);
            assertTrue("reaches the foot: " + Math.hypot(before[0], before[2]), Math.hypot(before[0], before[2]) >= 27);
            double off = Math.atan2(before[2], before[0]) - angle;
            assertTrue("keeps its side", Math.abs(Math.atan2(Math.sin(off), Math.cos(off))) < 0.7);
        }
        assertEquals("a wall of forbidden land stops it", 6,
                StreamPath.find((x, z) -> x > 9 ? null : 64, 0, 0, 0, 4, 28, new Random() {
                    @Override
                    public double nextDouble() {
                        return 0;
                    }
                }).stream().filter(c -> c[2] == 0).count());
    }
}
