package me.tearsmilk.volcanofy.eruption;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The way lava takes down a slope. Works on heights only, so it can be tested without a server. */
public final class StreamPath {

    /** The y of the ground block of a column, or null where lava may not go (water, not loaded, foreign land). */
    public interface Heights {
        Integer at(int x, int z);
    }

    private StreamPath() {}

    /**
     * Every step leads to a neighbour that is not higher and not closer to the middle; of those the lowest one
     * in the wanted direction is taken.
     *
     * @return {x, y of the ground block, z} in the order the lava covers them
     */
    public static List<int[]> find(Heights heights, int cx, int cz, double angle, double from, double to, Random random) {
        int x = cx + (int) Math.round(Math.cos(angle) * from);
        int z = cz + (int) Math.round(Math.sin(angle) * from);
        List<int[]> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Integer y = heights.at(x, z);
        while (y != null && out.size() < 400) {
            out.add(new int[] {x, y, z});
            seen.add((long) x << 32 ^ z & 0xffffffffL);
            double here = Math.hypot(x - cx, z - cz);
            if (here >= to) {
                break;
            }
            int[] best = null;
            double bestCost = Double.MAX_VALUE;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0];
                int nz = z + d[1];
                Integer ny = seen.contains((long) nx << 32 ^ nz & 0xffffffffL) ? null : heights.at(nx, nz);
                double away = Math.hypot(nx - cx, nz - cz);
                if (ny == null || ny > y || away < here - 0.3) {
                    continue;
                }
                double off = Math.atan2(nz - cz, nx - cx) - angle;
                off = Math.abs(Math.atan2(Math.sin(off), Math.cos(off)));
                double cost = Math.max(-3, ny - y) * 0.6 + off * away * 0.35 + (here - away) * 0.8 + random.nextDouble() * 0.8;
                if (cost < bestCost) {
                    bestCost = cost;
                    best = new int[] {nx, ny, nz};
                }
            }
            if (best == null) {
                break; // a hollow: the lava stays in it
            }
            x = best[0];
            y = best[1];
            z = best[2];
        }
        return out;
    }
}
