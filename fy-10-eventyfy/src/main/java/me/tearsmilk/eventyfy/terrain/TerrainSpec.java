package me.tearsmilk.eventyfy.terrain;

/** The block "mountain:" of a kind: what is built and how big. Immutable, any thread. */
public interface TerrainSpec {

    /** Biggest horizontal distance of a changed block. */
    int reach();

    /** Biggest height over the ground block. */
    int height();

    /** The same, smaller. The search tries it when the full size fits nowhere. @param scale 0.5..1, from 1 on this object itself */
    TerrainSpec scaled(double scale);

    /** Pure and heavy: off the server threads. The same land and seed must give the same plan. */
    Plan plan(Land land, long seed);

    /** Looks of the blocks of this role after the eruption, null when they stay as they are. */
    default Mix cold(Role role) {
        return null;
    }
}
