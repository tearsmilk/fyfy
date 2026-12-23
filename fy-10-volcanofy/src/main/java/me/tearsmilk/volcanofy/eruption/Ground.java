package me.tearsmilk.volcanofy.eruption;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/** The surface somebody can stand on. Only for the thread that owns the place. */
final class Ground {

    private Ground() {}

    /**
     * The highest block of a column that carries a player, leaves do not count.
     *
     * @param near where the surface is expected; matters only under a roof like the one of the Nether
     * @return its y, or null over water, lava, or nothing
     */
    static Integer y(World w, int x, int near, int z) {
        int y;
        if (w.getEnvironment() == World.Environment.NETHER) {
            y = Math.min(near + 24, 122);
            while (y > near - 32 && !passable(w.getBlockAt(x, y, z))) {
                y--;
            }
        } else {
            y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        }
        for (int i = 0; i < 48 && y > near - 64; i++, y--) {
            Block b = w.getBlockAt(x, y, z);
            if (b.isLiquid()) {
                return null;
            }
            if (!passable(b) && !isLeaves(b.getType())) {
                return y;
            }
        }
        return null;
    }

    /** The y of the highest block of water, or null. */
    static Integer water(World w, int x, int near, int z) {
        for (int y = near + 40; y >= near - 2; y--) {
            Block b = w.getBlockAt(x, y, z);
            if (!b.isEmpty()) {
                return b.getType() == Material.WATER ? y : null;
            }
        }
        return null;
    }

    private static boolean passable(Block b) {
        return b.isEmpty() || b.isPassable() && !b.isLiquid();
    }

    static boolean isLeaves(Material m) {
        return m.name().endsWith("LEAVES");
    }

    /** Where a thing lies on this block, in the middle of its top. */
    static Location top(World w, int x, int y, int z) {
        double height = w.getBlockAt(x, y, z).getBoundingBox().getMaxY();
        return new Location(w, x + 0.5, Math.max(y, Math.min(y + 1.5, height)) + 0.05, z + 0.5);
    }

    static boolean loaded(World w, int x, int z) {
        return w.isChunkLoaded(x >> 4, z >> 4);
    }
}
