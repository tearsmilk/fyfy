package me.tearsmilk.startyfy.axe;

/** Which blocks of a box belong to a figure. */
public abstract class Shape {

    public final Box box;

    protected Shape(Box box) {
        this.box = box;
    }

    public abstract boolean contains(int x, int y, int z);

    public static Shape all(Box box) {
        return new Shape(box) {
            @Override
            public boolean contains(int x, int y, int z) {
                return box.contains(x, y, z);
            }
        };
    }

    /** The four sides without floor and ceiling. */
    public static Shape walls(Box b) {
        return new Shape(b) {
            @Override
            public boolean contains(int x, int y, int z) {
                return b.contains(x, y, z) && (x == b.x1 || x == b.x2 || z == b.z1 || z == b.z2);
            }
        };
    }

    /** All six sides. */
    public static Shape outline(Box b) {
        return new Shape(b) {
            @Override
            public boolean contains(int x, int y, int z) {
                return b.contains(x, y, z) && (x == b.x1 || x == b.x2 || z == b.z1 || z == b.z2 || y == b.y1 || y == b.y2);
            }
        };
    }

    /** A ball with the centre in the middle of a block; half a block is added to the radii, which gives round figures. */
    public static Shape ellipsoid(int cx, int cy, int cz, double rx, double ry, double rz, boolean hollow) {
        double ax = rx + .5;
        double ay = ry + .5;
        double az = rz + .5;
        return new Shape(new Box(cx - (int) Math.ceil(rx), cy - (int) Math.ceil(ry), cz - (int) Math.ceil(rz),
                cx + (int) Math.ceil(rx), cy + (int) Math.ceil(ry), cz + (int) Math.ceil(rz))) {
            private boolean in(int x, int y, int z) {
                double dx = x / ax;
                double dy = y / ay;
                double dz = z / az;
                return dx * dx + dy * dy + dz * dz <= 1;
            }

            @Override
            public boolean contains(int px, int py, int pz) {
                int x = px - cx;
                int y = py - cy;
                int z = pz - cz;
                return in(x, y, z) && !(hollow && in(x + 1, y, z) && in(x - 1, y, z)
                        && in(x, y + 1, z) && in(x, y - 1, z) && in(x, y, z + 1) && in(x, y, z - 1));
            }
        };
    }

    /** Stands on (cx, y, cz). A hollow one has walls only, no floor and no ceiling. */
    public static Shape cylinder(int cx, int y0, int cz, double rx, double rz, int height, boolean hollow) {
        double ax = rx + .5;
        double az = rz + .5;
        return new Shape(new Box(cx - (int) Math.ceil(rx), y0, cz - (int) Math.ceil(rz),
                cx + (int) Math.ceil(rx), y0 + height - 1, cz + (int) Math.ceil(rz))) {
            private boolean in(int x, int z) {
                double dx = x / ax;
                double dz = z / az;
                return dx * dx + dz * dz <= 1;
            }

            @Override
            public boolean contains(int px, int py, int pz) {
                int x = px - cx;
                int z = pz - cz;
                return py >= box.y1 && py <= box.y2 && in(x, z)
                        && !(hollow && in(x + 1, z) && in(x - 1, z) && in(x, z + 1) && in(x, z - 1));
            }
        };
    }

    /** size layers high; the lowest is size * 2 - 1 blocks wide. A hollow one has the slopes only. */
    public static Shape pyramid(int cx, int y0, int cz, int size, boolean hollow) {
        return new Shape(new Box(cx - size + 1, y0, cz - size + 1, cx + size - 1, y0 + size - 1, cz + size - 1)) {
            @Override
            public boolean contains(int px, int py, int pz) {
                int r = size - 1 - (py - y0);
                int x = Math.abs(px - cx);
                int z = Math.abs(pz - cz);
                return py >= y0 && r >= 0 && x <= r && z <= r && (!hollow || x == r || z == r);
            }
        };
    }
}
