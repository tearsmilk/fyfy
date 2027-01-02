package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.eruption.Arc;

/**
 * The way of a present from the branches to its place. A picture in the air lands on the first block it touches, so the
 * way is chosen free of the glass, the branches and the hill. No Bukkit.
 */
final class Throw {

    interface Blocks {
        /** Whether something stands there that stops a falling block. */
        boolean solid(int x, int y, int z);
    }

    /** Half of the width of a falling block, and its height. */
    private static final double HALF = 0.49;
    private static final double TALL = 0.98;
    /** Where it leaves the tree: part of the height. */
    private static final double[] FROM = {0.85, 0.7, 0.55, 0.4, 0.25, 0.12};
    private static final double[] RISE = {3, 1.5, 0.6, 0.1};
    /** The side it leaves the tree on, seen from its place. */
    private static final double[] TURN = {0, 0.5, -0.5, 1, -1, 1.6, -1.6};
    /** The tree is not wider. */
    private static final double WIDEST = 18;
    /** On the last ticks it may brush the slope beside its place. */
    static final int END = 4;

    private final Blocks blocks;

    Throw(Blocks blocks) {
        this.blocks = blocks;
    }

    /**
     * @param x    the middle of the tree
     * @param foot and its lowest and highest point
     * @param tx   the middle of the place, ty its floor
     * @return from as high as possible with a free way; when there is none, the one that is free for the longest part
     */
    Arc find(double x, double z, double foot, double top, double tx, double ty, double tz) {
        double angle = Math.atan2(tz - z, tx - x);
        Arc best = null;
        double part = -1;
        for (double turn : TURN) {
            double dx = Math.cos(angle + turn);
            double dz = Math.sin(angle + turn);
            for (double h : FROM) {
                double y = foot + (top - foot) * h;
                double out = y < ty ? -1 : edge(x, y, z, dx, dz);
                for (int i = 0; out >= 0 && i < RISE.length; i++) {
                    Arc arc = Arc.between(x + dx * out, y, z + dz * out, tx, ty, tz, RISE[i]);
                    int free = free(arc);
                    if (free >= arc.ticks - END) {
                        return arc;
                    }
                    if (free / (double) arc.ticks > part) {
                        part = free / (double) arc.ticks;
                        best = arc;
                    }
                }
            }
        }
        return best != null ? best : Arc.between(x, top + 1.2, z, tx, ty, tz, 0.5);
    }

    /** Just outside the branches in this direction, -1 = no room. */
    private double edge(double x, double y, double z, double dx, double dz) {
        double since = -1;
        for (double way = 1; way < WIDEST; way += 0.5) {
            if (touches(x + dx * way, y, z + dz * way)) {
                since = -1;
            } else {
                since = since < 0 ? way : since;
                if (way - since >= 1.5) {
                    return since;
                }
            }
        }
        return -1;
    }

    /** Ticks until it touches something, arc.ticks when it never does. */
    int free(Arc arc) {
        for (int t = 0; t < arc.ticks; t++) {
            double x = arc.x(t);
            double y = arc.y(t);
            double z = arc.z(t);
            double mx = arc.x(t + 1) - x;
            double my = arc.y(t + 1) - y;
            double mz = arc.z(t + 1) - z;
            int parts = (int) Math.ceil(Math.max(Math.abs(my), Math.max(Math.abs(mx), Math.abs(mz))) / 0.4) + 1;
            for (int i = 0; i < parts; i++) {
                double q = i / (double) parts;
                if (touches(x + mx * q, y + my * q, z + mz * q)) {
                    return t;
                }
            }
        }
        return arc.ticks;
    }

    private boolean touches(double x, double y, double z) {
        int x2 = (int) Math.floor(x + HALF);
        int y2 = (int) Math.floor(y + TALL);
        int z2 = (int) Math.floor(z + HALF);
        for (int i = (int) Math.floor(x - HALF); i <= x2; i++) {
            for (int j = (int) Math.floor(y); j <= y2; j++) {
                for (int k = (int) Math.floor(z - HALF); k <= z2; k++) {
                    if (blocks.solid(i, j, k)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
