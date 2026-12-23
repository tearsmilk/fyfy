package me.tearsmilk.volcanofy.terrain;

/** The place before the mountain. Coordinates are relative to its middle block on the ground. */
public interface Land {

    int NO_GROUND = Integer.MIN_VALUE;

    enum Kind {
        AIR,
        /** Grass, flowers, snow, leaves, trunks: burns away and comes back. */
        PLANT,
        /** A whole natural block. */
        SOLID,
        LIQUID,
        /** Chests, signs, doors, portals...: nothing is put here and nothing next to it is taken. */
        KEEP
    }

    /** The highest natural block somebody could stand on, or NO_GROUND. */
    int ground(int dx, int dz);

    /** The highest block that is not air, at least {@link #ground}. */
    int top(int dx, int dz);

    Kind at(int dx, int dy, int dz);
}
