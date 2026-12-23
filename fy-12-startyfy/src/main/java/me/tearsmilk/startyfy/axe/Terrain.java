package me.tearsmilk.startyfy.axe;

import java.util.ArrayDeque;
import java.util.BitSet;

/** Sums about the ground, without the server. */
public final class Terrain {

    /** No ground in this column. */
    public static final int NONE = Integer.MIN_VALUE;

    private static final double[][] WEIGHTS = new double[5][5];

    static {
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                WEIGHTS[x + 2][z + 2] = Math.exp(-(x * x + z * z) / 2.0);
            }
        }
    }

    private Terrain() {}

    /** Heights of a field [x][z], each round evened out with its neighbours. Columns without ground stay without. */
    public static int[][] smooth(int[][] heights, int rounds) {
        int w = heights.length;
        int l = heights[0].length;
        double[][] now = new double[w][l];
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < l; z++) {
                now[x][z] = heights[x][z] == NONE ? Double.NaN : heights[x][z];
            }
        }
        for (int r = 0; r < rounds; r++) {
            double[][] next = new double[w][l];
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < l; z++) {
                    if (Double.isNaN(now[x][z])) {
                        next[x][z] = Double.NaN;
                        continue;
                    }
                    double sum = 0;
                    double weight = 0;
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            int ax = x + dx;
                            int az = z + dz;
                            if (ax >= 0 && az >= 0 && ax < w && az < l && !Double.isNaN(now[ax][az])) {
                                sum += now[ax][az] * WEIGHTS[dx + 2][dz + 2];
                                weight += WEIGHTS[dx + 2][dz + 2];
                            }
                        }
                    }
                    next[x][z] = sum / weight;
                }
            }
            now = next;
        }
        int[][] out = new int[w][l];
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < l; z++) {
                out[x][z] = Double.isNaN(now[x][z]) ? NONE : (int) Math.round(now[x][z]);
            }
        }
        return out;
    }

    /** A box of yes/no, numbered from its smallest corner. */
    public static final class Bits {
        public final Box box;
        private final BitSet bits;

        public Bits(Box box) {
            this.box = box;
            this.bits = new BitSet((int) box.volume());
        }

        private int index(int x, int y, int z) {
            return ((y - box.y1) * box.length() + z - box.z1) * box.width() + x - box.x1;
        }

        /** Regions of a Folia server write at the same time. */
        public synchronized void set(int x, int y, int z) {
            bits.set(index(x, y, z));
        }

        public boolean get(int x, int y, int z) {
            return box.contains(x, y, z) && bits.get(index(x, y, z));
        }

        public int count() {
            return bits.cardinality();
        }
    }

    /**
     * Everything that hangs together with one of the starting blocks inside of the box and is set.
     * @param down only sideways and down, the way water runs
     */
    public static Bits connected(Bits all, int[][] starts, boolean down, double radius, int cx, int cy, int cz) {
        Bits out = new Bits(all.box);
        ArrayDeque<int[]> next = new ArrayDeque<>();
        for (int[] s : starts) {
            if (all.get(s[0], s[1], s[2]) && !out.get(s[0], s[1], s[2])) {
                out.set(s[0], s[1], s[2]);
                next.add(s);
            }
        }
        double most = (radius + .5) * (radius + .5);
        int[][] ways = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};
        while (!next.isEmpty()) {
            int[] p = next.poll();
            for (int i = 0; i < (down ? 5 : 6); i++) {
                int x = p[0] + ways[i][0];
                int y = p[1] + ways[i][1];
                int z = p[2] + ways[i][2];
                double dx = x - cx;
                double dy = y - cy;
                double dz = z - cz;
                if (dx * dx + dy * dy + dz * dz <= most && all.get(x, y, z) && !out.get(x, y, z)) {
                    out.set(x, y, z);
                    next.add(new int[] {x, y, z});
                }
            }
        }
        return out;
    }

    /** The set blocks that no air from outside of the box can reach within `thickness` layers: what //hollow takes out. */
    public static Bits inside(Bits solid, int thickness) {
        Box b = solid.box;
        Bits open = new Bits(b); // air that hangs together with the outside
        ArrayDeque<int[]> next = new ArrayDeque<>();
        for (int x = b.x1; x <= b.x2; x++) {
            for (int y = b.y1; y <= b.y2; y++) {
                for (int z = b.z1; z <= b.z2; z++) {
                    if ((x == b.x1 || x == b.x2 || y == b.y1 || y == b.y2 || z == b.z1 || z == b.z2) && !solid.get(x, y, z)) {
                        open.set(x, y, z);
                        next.add(new int[] {x, y, z});
                    }
                }
            }
        }
        int[][] ways = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};
        while (!next.isEmpty()) {
            int[] p = next.poll();
            for (int[] w : ways) {
                int x = p[0] + w[0];
                int y = p[1] + w[1];
                int z = p[2] + w[2];
                if (b.contains(x, y, z) && !solid.get(x, y, z) && !open.get(x, y, z)) {
                    open.set(x, y, z);
                    next.add(new int[] {x, y, z});
                }
            }
        }
        Bits shell = open; // grows inwards by one layer each time; outside of the box counts as open too
        for (int i = 0; i < thickness; i++) {
            Bits more = new Bits(b);
            for (int x = b.x1; x <= b.x2; x++) {
                for (int y = b.y1; y <= b.y2; y++) {
                    for (int z = b.z1; z <= b.z2; z++) {
                        boolean near = shell.get(x, y, z);
                        for (int w = 0; w < 6 && !near; w++) {
                            int ax = x + ways[w][0];
                            int ay = y + ways[w][1];
                            int az = z + ways[w][2];
                            near = !b.contains(ax, ay, az) || shell.get(ax, ay, az);
                        }
                        if (near) {
                            more.set(x, y, z);
                        }
                    }
                }
            }
            shell = more;
        }
        Bits out = new Bits(b);
        for (int x = b.x1; x <= b.x2; x++) {
            for (int y = b.y1; y <= b.y2; y++) {
                for (int z = b.z1; z <= b.z2; z++) {
                    if (solid.get(x, y, z) && !shell.get(x, y, z)) {
                        out.set(x, y, z);
                    }
                }
            }
        }
        return out;
    }
}
