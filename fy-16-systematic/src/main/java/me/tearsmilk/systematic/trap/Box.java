package me.tearsmilk.systematic.trap;

import java.util.ArrayList;
import java.util.List;

/**
 * The hollow box of a trap, in block coordinates, both corners included. Pure numbers, no world.
 * The walls, the floor and the ceiling are the shell; what is between them is the inside.
 */
public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    /**
     * Around a player standing on the block at feet height {@code y}: the floor is the layer under his feet,
     * he stands in the middle column.
     *
     * @param width  outer size along x and z, an odd number (an even one is made one larger)
     * @param height outer height, floor and ceiling included
     */
    public static Box around(int x, int y, int z, int width, int height) {
        int half = Math.max(1, width / 2);
        int floor = y - 1;
        return new Box(x - half, floor, z - half, x + half, floor + Math.max(3, height) - 1, z + half);
    }

    public boolean onShell(int x, int y, int z) {
        return contains(x, y, z) && (x == minX || x == maxX || y == minY || y == maxY || z == minZ || z == maxZ);
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** Strictly between the walls, the floor and the ceiling. */
    public boolean inside(double x, double y, double z) {
        return x >= minX + 1 && x < maxX && y >= minY + 1 && y < maxY && z >= minZ + 1 && z < maxZ;
    }

    public boolean intersects(Box o) {
        return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    /** Whether some block of the box comes within r of the point, looked at from above. */
    public boolean nearXZ(double x, double z, double r) {
        double dx = Math.max(Math.max(minX - x, 0), x - (maxX + 1));
        double dz = Math.max(Math.max(minZ - z, 0), z - (maxZ + 1));
        return dx * dx + dz * dz < r * r;
    }

    /** Every block of the shell, the floor first, then the walls from the bottom up, the ceiling last. */
    public List<int[]> shell() {
        List<int[]> out = new ArrayList<>();
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (onShell(x, y, z)) {
                        out.add(new int[] {x, y, z});
                    }
                }
            }
        }
        return out;
    }

    public int width() {
        return maxX - minX + 1;
    }

    public int height() {
        return maxY - minY + 1;
    }

    public double centerX() {
        return (minX + maxX + 1) / 2.0;
    }

    public double centerY() {
        return (minY + maxY + 1) / 2.0;
    }

    public double centerZ() {
        return (minZ + maxZ + 1) / 2.0;
    }

    /** One number for a block, as a key of a map. Enough for x and z up to 33 million and any height. */
    public static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public String text() {
        return minX + " " + minY + " " + minZ + " " + maxX + " " + maxY + " " + maxZ;
    }

    /** @throws IllegalArgumentException when it is not six numbers */
    public static Box parse(String text) {
        String[] p = text.trim().split("\\s+");
        if (p.length != 6) {
            throw new IllegalArgumentException("not a box: " + text);
        }
        int[] n = new int[6];
        for (int i = 0; i < 6; i++) {
            n[i] = Integer.parseInt(p[i]);
        }
        return new Box(n[0], n[1], n[2], n[3], n[4], n[5]);
    }
}
