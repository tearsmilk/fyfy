package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.arena.Arena;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which places of an arena can be reached on foot from the spot of the boss. Found once per fight:
 * the terrain is protected, so it does not change. Players elsewhere stand on a tower or in a hole.
 */
final class Reach {

    private static final int LIMIT = 60000;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final Set<Long> cells = new HashSet<>();
    private final List<int[]> order = new ArrayList<>();
    private final boolean full;

    /** On the thread that owns the arena, all chunks loaded. */
    Reach(Arena arena, Location from) {
        World w = from.getWorld();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        int y = from.getBlockY();
        while (y > arena.box.minY && open(w, from.getBlockX(), y - 1, from.getBlockZ())) {
            y--;
        }
        add(queue, from.getBlockX(), y, from.getBlockZ());
        while (!queue.isEmpty() && cells.size() < LIMIT) {
            int[] c = queue.poll();
            for (int[] side : SIDES) {
                int x = c[0] + side[0];
                int z = c[2] + side[1];
                if (!arena.box.contains(x, arena.box.minY, z, 0)) {
                    continue;
                }
                if (open(w, x, c[1], z) && open(w, x, c[1] + 1, z)) {
                    int down = c[1];
                    while (down > arena.box.minY && open(w, x, down - 1, z) && !w.getBlockAt(x, down, z).isLiquid()) {
                        down--;
                    }
                    add(queue, x, down, z);
                } else if (open(w, c[0], c[1] + 2, c[2]) && open(w, x, c[1] + 1, z) && open(w, x, c[1] + 2, z)) {
                    add(queue, x, c[1] + 1, z);
                }
            }
        }
        full = queue.isEmpty();
    }

    private static boolean open(World w, int x, int y, int z) {
        Block b = w.getBlockAt(x, y, z);
        return b.isPassable();
    }

    private void add(ArrayDeque<int[]> queue, int x, int y, int z) {
        if (cells.add(key(x, y, z))) {
            int[] cell = {x, y, z};
            queue.add(cell);
            order.add(cell);
        }
    }

    private static long key(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    int size() {
        return cells.size();
    }

    /** Close enough to a reachable place to be hit there. True for everything when the arena was too large to search. */
    boolean near(Location at) {
        if (!full) {
            return true;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    if (cells.contains(key(at.getBlockX() + dx, at.getBlockY() + dy, at.getBlockZ() + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Is this exact block a place to stand on that can be walked to? */
    boolean stands(Location at) {
        return cells.contains(key(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
    }

    /** All standing places, for abilities that need a random one: {x, y, z}. */
    int[] pick(java.util.Random random) {
        if (cells.isEmpty()) {
            return null;
        }
        return order.get(random.nextInt(order.size()));
    }
}
