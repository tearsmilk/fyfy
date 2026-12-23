package me.tearsmilk.volcanofy.terrain;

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
    CLEAR
}
