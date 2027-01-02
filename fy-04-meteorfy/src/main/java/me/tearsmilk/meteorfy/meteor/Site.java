package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

/** The chosen landing place and the box protected around it. */
public final class Site {

    public final World world;
    /** The ground block in the middle. */
    public final int x;
    public final int y;
    public final int z;
    /** Set by an admin: natural ground and regions are not required. */
    public final boolean fixed;
    /** How many places were looked at, for the log. */
    public int attempts;
    public final Form form;
    /** Chunks that have our ticket because of this place. */
    public final java.util.List<int[]> held = new java.util.ArrayList<>();
    /** Blocks outside the box that are protected too: the pieces that flew away. */
    private volatile java.util.Set<Long> guarded = java.util.Collections.emptySet();
    private final int radius;
    private final int minY;
    private final int maxY;

    public Site(World world, int x, int y, int z, boolean fixed, Form form) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.fixed = fixed;
        this.form = form;
        this.radius = form.bowl + Form.MARGIN;
        this.minY = y + form.bottom - Form.MARGIN;
        this.maxY = y + form.top + Form.MARGIN;
    }

    public void guard(java.util.Set<Long> blocks) {
        guarded = blocks;
    }

    public boolean contains(Block b) {
        return inBox(b) || guarded.contains(Cell.key(b.getX(), b.getY(), b.getZ())) && b.getWorld().equals(world);
    }

    private boolean inBox(Block b) {
        return Math.abs(b.getX() - x) <= radius && Math.abs(b.getZ() - z) <= radius
                && b.getY() >= minY && b.getY() <= maxY && b.getWorld().equals(world);
    }

    public BoundingBox box() {
        return new BoundingBox(x - radius, minY, z - radius, x + radius + 1, maxY + 1, z + radius + 1);
    }

    /** The farthest block that may change, pieces included. */
    public int reach() {
        return radius + Pieces.reach(form.size);
    }

    public int radius() {
        return radius;
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    public Location at(double dy) {
        return new Location(world, x + 0.5, y + dy, z + 0.5);
    }

    /** {chunkX, chunkZ} of every chunk the zone touches, the middle one first. */
    public int[][] chunks() {
        return chunks(x, z, radius);
    }

    public static int[][] chunks(int x, int z, int radius) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        out.add(new int[] {x >> 4, z >> 4});
        for (int cx = x - radius >> 4; cx <= x + radius >> 4; cx++) {
            for (int cz = z - radius >> 4; cz <= z + radius >> 4; cz++) {
                if (cx != x >> 4 || cz != z >> 4) {
                    out.add(new int[] {cx, cz});
                }
            }
        }
        return out.toArray(new int[0][]);
    }
}
