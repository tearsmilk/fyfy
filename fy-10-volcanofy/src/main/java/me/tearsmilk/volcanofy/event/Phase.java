package me.tearsmilk.volcanofy.event;

import java.util.Locale;

/** The life of a volcano, in this order. */
public enum Phase {
    /** Looking for a place; nobody knows about it yet. */
    SEARCHING,
    /** The place is known and announced. Nothing has changed in the world. */
    COUNTDOWN,
    /** The ground shakes and smokes, the mountain is being planned. Nothing has changed in the world. */
    TREMOR,
    /** The mountain rises. From here on the land has to be put back. */
    GROWTH,
    /** The mountain stands, the last seconds before the eruption. */
    RUMBLE,
    ERUPTION,
    /** The last loot, the heart lies in the crater. */
    COOLING,
    /** The mountain goes down and the land comes back. */
    SINKING,
    OVER;

    /** For texts and config: "eruption". */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether blocks of the mountain may be in the world. */
    public boolean built() {
        return this == GROWTH || this == RUMBLE || this == ERUPTION || this == COOLING || this == SINKING;
    }
}
