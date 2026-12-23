package me.tearsmilk.volcanofy.event;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the volcano stands. All chunks up to {@link #reach} are loaded and held by our tickets until the end,
 * so on Folia they are one region: code started with sched().regionLater(place.at(0), ...) owns all of them.
 */
public final class Place {

    public static final int NO_GROUND = Integer.MIN_VALUE;

    public final World world;
    /** The ground block in the middle. */
    public final int x;
    public final int y;
    public final int z;
    /** An exact place set by an admin: natural ground and regions were not required. */
    public final boolean fixed;
    /** Radius of the mountain with its scorched foot. */
    public final int radius;
    /** Radius of the whole zone: loot, bombs and streams stay inside, the PvP rule works here. Always bigger than radius. */
    public final int reach;
    /** Natural ground (y of the block, plants and trees not counted) at [dx + reach][dz + reach] from the time of the search. NO_GROUND where unknown. */
    final int[][] ground;
    int attempts;
    final List<int[]> held = new ArrayList<>();

    Place(World world, int x, int y, int z, boolean fixed, int radius, int reach, int[][] ground) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.fixed = fixed;
        this.radius = radius;
        this.reach = reach;
        this.ground = ground;
    }

    /** The middle of the column, dy blocks above the ground block. */
    public Location at(double dy) {
        return new Location(world, x + 0.5, y + dy, z + 0.5);
    }

    /** Natural ground height of a world column, or NO_GROUND. */
    public int groundAt(int wx, int wz) {
        int i = wx - x + reach;
        int k = wz - z + reach;
        return i < 0 || k < 0 || i >= ground.length || k >= ground.length ? NO_GROUND : ground[i][k];
    }

    public double flatDistance(Location l) {
        return Math.hypot(l.getX() - x - 0.5, l.getZ() - z - 0.5);
    }

    /** In the round zone of the event at any height. */
    public boolean inZone(Location l) {
        return world.equals(l.getWorld()) && flatDistance(l) <= reach + 0.5;
    }

    /** {chunkX, chunkZ} of every chunk within the distance, the middle one first. */
    public static List<int[]> chunks(int x, int z, int radius) {
        List<int[]> out = new ArrayList<>();
        for (int cx = x - radius >> 4; cx <= x + radius >> 4; cx++) {
            for (int cz = z - radius >> 4; cz <= z + radius >> 4; cz++) {
                out.add(new int[] {cx, cz});
            }
        }
        out.sort(java.util.Comparator.comparingInt(c -> Math.max(Math.abs(c[0] - (x >> 4)), Math.abs(c[1] - (z >> 4)))));
        return out;
    }
}
