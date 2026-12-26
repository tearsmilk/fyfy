package me.tearsmilk.rainfy.api;

import java.util.Locale;

/** Moments of a rain. In a rain file the key is the lower-case name with dashes: on-drop-pickup. */
public enum Trigger {
    /** The countdown began. Nobody is in the rain yet, so player actions go to everybody in the zone. */
    ON_ANNOUNCE,
    /** The rain has begun and the players in the zone have already entered it. */
    ON_START,
    ON_SECOND,
    /** Every N ticks, "every" in the config. */
    ON_INTERVAL,
    ON_PLAYER_ENTER,
    /** Left the zone or the server while it rains. Not called when the rain ends: that is ON_END. */
    ON_PLAYER_LEAVE,
    /** The player stands under open sky without protection, every N ticks. */
    ON_PLAYER_WET,
    /** The player took cover (roof, helmet, umbrella); with "every" it repeats while covered. */
    ON_PLAYER_SHELTERED,
    ON_DROP_SPAWN,
    ON_DROP_LAND,
    ON_DROP_PICKUP,
    ON_DROP_HIT_PLAYER,
    /** Player is the killer, {victim} the killed player. */
    ON_PLAYER_KILL,
    ON_PLAYER_DEATH,
    /** A player in the rain killed any mob; the condition "rain-mob" tells ours from the others. */
    ON_MOB_KILL,
    /** "at" percent of the duration has passed. */
    ON_PHASE,
    ON_END,
    /** After the end, for the player at place "at" by score. */
    ON_TOP_PLAYER;

    private final String key = name().toLowerCase(Locale.ROOT).replace('_', '-');

    public String key() {
        return key;
    }

    public static Trigger byKey(String key) {
        for (Trigger t : values()) {
            if (t.key.equalsIgnoreCase(key)) {
                return t;
            }
        }
        return null;
    }
}
