package me.tearsmilk.skillsfy.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Which blocks fall together with the first one. The first one is never in the answer. */
public final class Chain {

    public interface Same {
        /** Whether the block at this distance from the first one belongs to it. */
        boolean test(int x, int y, int z);
    }

    private Chain() {
    }

    /** Everything that touches, corners too, nearest first. @param up only the same height and above, for trees @param reach greatest distance to the sides */
    public static List<int[]> vein(Same same, int max, int reach, boolean up) {
        List<int[]> out = new ArrayList<>();
        Set<List<Integer>> seen = new HashSet<>();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        seen.add(Arrays.asList(0, 0, 0));
        next.add(new int[3]);
        while (!next.isEmpty() && out.size() < max) {
            int[] s = next.poll();
            for (int dy = up ? 0 : -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int[] n = {s[0] + dx, s[1] + dy, s[2] + dz};
                        if (out.size() >= max || Math.abs(n[0]) > reach || Math.abs(n[2]) > reach || Math.abs(n[1]) > (up ? 40 : reach)
                                || !seen.add(Arrays.asList(n[0], n[1], n[2]))) {
                            continue;
                        }
                        if (same.test(n[0], n[1], n[2])) {
                            out.add(n);
                            next.add(n);
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * A flat square around the block, across the look of the player.
     * @param dx,dy,dz the main direction of the look, one of them is not 0
     */
    public static List<int[]> square(Same same, int radius, int max, int dx, int dy, int dz) {
        List<int[]> out = new ArrayList<>();
        for (int r = 1; r <= radius; r++) {
            for (int a = -r; a <= r; a++) {
                for (int b = -r; b <= r; b++) {
                    if (Math.max(Math.abs(a), Math.abs(b)) != r || out.size() >= max) {
                        continue;
                    }
                    int x = dx != 0 ? 0 : a;
                    int y = dy != 0 ? 0 : dx != 0 ? a : b;
                    int z = dz != 0 ? 0 : b;
                    if (same.test(x, y, z)) {
                        out.add(new int[] {x, y, z});
                    }
                }
            }
        }
        return out;
    }

    /** Straight on from the block until something else comes. */
    public static List<int[]> line(Same same, int length, int dx, int dy, int dz) {
        List<int[]> out = new ArrayList<>();
        for (int i = 1; i <= length && same.test(dx * i, dy * i, dz * i); i++) {
            out.add(new int[] {dx * i, dy * i, dz * i});
        }
        return out;
    }
}
