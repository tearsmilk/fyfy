package me.tearsmilk.minesfy.mine;

import org.bukkit.Location;

/** Inclusive block box. */
public final class Cuboid {

    public final int minX;
    public final int minY;
    public final int minZ;
    public final int maxX;
    public final int maxY;
    public final int maxZ;

    public Cuboid(int x1, int y1, int z1, int x2, int y2, int z2) {
        minX = Math.min(x1, x2);
        minY = Math.min(y1, y2);
        minZ = Math.min(z1, z2);
        maxX = Math.max(x1, x2);
        maxY = Math.max(y1, y2);
        maxZ = Math.max(z1, z2);
    }

    public boolean contains(int x, int y, int z, int padding) {
        return x >= minX - padding && x <= maxX + padding && y >= minY - padding && y <= maxY + padding
                && z >= minZ - padding && z <= maxZ + padding;
    }

    public boolean contains(Location at, int padding) {
        return contains(at.getBlockX(), at.getBlockY(), at.getBlockZ(), padding);
    }

    public boolean overlaps(Cuboid o) {
        return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    public long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Cuboid)) {
            return false;
        }
        Cuboid o = (Cuboid) other;
        return minX == o.minX && minY == o.minY && minZ == o.minZ && maxX == o.maxX && maxY == o.maxY && maxZ == o.maxZ;
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(new int[] {minX, minY, minZ, maxX, maxY, maxZ});
    }

    /** Squared distance from a point to the box, 0 inside. */
    public double distanceSquared(Location at) {
        double dx = Math.max(0, Math.max(minX - at.getX(), at.getX() - maxX - 1));
        double dy = Math.max(0, Math.max(minY - at.getY(), at.getY() - maxY - 1));
        double dz = Math.max(0, Math.max(minZ - at.getZ(), at.getZ() - maxZ - 1));
        return dx * dx + dy * dy + dz * dz;
    }
}
