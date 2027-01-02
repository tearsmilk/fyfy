package me.tearsmilk.startyfy.axe;

/** A box of blocks, both corners inside. Never changes. */
public final class Box {

    public final int x1;
    public final int y1;
    public final int z1;
    public final int x2;
    public final int y2;
    public final int z2;

    public Box(int ax, int ay, int az, int bx, int by, int bz) {
        x1 = Math.min(ax, bx);
        y1 = Math.min(ay, by);
        z1 = Math.min(az, bz);
        x2 = Math.max(ax, bx);
        y2 = Math.max(ay, by);
        z2 = Math.max(az, bz);
    }

    public int width() {
        return x2 - x1 + 1;
    }

    public int height() {
        return y2 - y1 + 1;
    }

    public int length() {
        return z2 - z1 + 1;
    }

    public long volume() {
        return (long) width() * height() * length();
    }

    public boolean contains(int x, int y, int z) {
        return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
    }

    public boolean contains(Box b) {
        return b.x1 >= x1 && b.x2 <= x2 && b.y1 >= y1 && b.y2 <= y2 && b.z1 >= z1 && b.z2 <= z2;
    }

    public boolean touches(Box b) {
        return b.x1 <= x2 && b.x2 >= x1 && b.y1 <= y2 && b.y2 >= y1 && b.z1 <= z2 && b.z2 >= z1;
    }

    public Box shift(int dx, int dy, int dz) {
        return new Box(x1 + dx, y1 + dy, z1 + dz, x2 + dx, y2 + dy, z2 + dz);
    }

    /** Moves the side that looks to the direction (one of the axes) outwards by n. */
    public Box expand(int dx, int dy, int dz, int n) {
        return new Box(x1 + Math.min(0, dx) * n, y1 + Math.min(0, dy) * n, z1 + Math.min(0, dz) * n,
                x2 + Math.max(0, dx) * n, y2 + Math.max(0, dy) * n, z2 + Math.max(0, dz) * n);
    }

    /** Moves the side that looks away from the direction inwards by n; null when nothing would be left. */
    public Box contract(int dx, int dy, int dz, int n) {
        int ax = x1 + Math.max(0, dx) * n;
        int ay = y1 + Math.max(0, dy) * n;
        int az = z1 + Math.max(0, dz) * n;
        int bx = x2 + Math.min(0, dx) * n;
        int by = y2 + Math.min(0, dy) * n;
        int bz = z2 + Math.min(0, dz) * n;
        return ax > bx || ay > by || az > bz ? null : new Box(ax, ay, az, bx, by, bz);
    }

    public Box grow(int n) {
        return new Box(x1 - n, y1 - n, z1 - n, x2 + n, y2 + n, z2 + n);
    }

    /** The common part, or null. */
    public Box cut(Box b) {
        return touches(b) ? new Box(Math.max(x1, b.x1), Math.max(y1, b.y1), Math.max(z1, b.z1),
                Math.min(x2, b.x2), Math.min(y2, b.y2), Math.min(z2, b.z2)) : null;
    }

    public Box around(Box b) {
        return new Box(Math.min(x1, b.x1), Math.min(y1, b.y1), Math.min(z1, b.z1),
                Math.max(x2, b.x2), Math.max(y2, b.y2), Math.max(z2, b.z2));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Box)) {
            return false;
        }
        Box b = (Box) o;
        return x1 == b.x1 && y1 == b.y1 && z1 == b.z1 && x2 == b.x2 && y2 == b.y2 && z2 == b.z2;
    }

    @Override
    public int hashCode() {
        return ((((x1 * 31 + y1) * 31 + z1) * 31 + x2) * 31 + y2) * 31 + z2;
    }

    @Override
    public String toString() {
        return x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2;
    }
}
