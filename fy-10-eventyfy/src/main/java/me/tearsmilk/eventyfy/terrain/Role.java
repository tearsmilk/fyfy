package me.tearsmilk.eventyfy.terrain;

/** What a block of the mountain is for: it decides the list in the config its material comes from. */
public enum Role {
    /** Inside, seen only while the mountain grows. */
    CORE,
    LOW, MID, HIGH,
    /** Around the crater. */
    RIM,
    /** Under the lava lake, and glowing lines on the slopes. */
    VEIN,
    /** Surface of the crater. */
    LAKE,
    /** Pools on the steps of a terraced mountain. */
    POOL,
    /** Needles and boulders. */
    SPIKE,
    /** Scorched ground around the mountain. */
    FOOT,
    /** Plants that burn away. */
    CLEAR,
    /** Walls and ribs of the dome, and the glass between them. */
    FRAME, GLASS,
    TRUNK, LEAVES,
    /** Glass balls and other things that do not shine. */
    BALL,
    /** Lamps of the tree: dark until the presents come, then they blink. */
    LIGHT,
    STAR,
    /** Thin snow on branches and stones. */
    SNOW,
    PATH,
    /** Small things on the hill: spruces, stones, sweets, snowmen, lanterns. */
    DECOR,
    /** Free air where a present will stand. One can walk through it; it is no ground. */
    GIFT;

    /** Over the heads: no ground to be put on, although it is whole blocks. */
    public boolean overhead() {
        return this == FRAME || this == GLASS || this == TRUNK || this == LEAVES || this == BALL || this == LIGHT || this == STAR;
    }
}
