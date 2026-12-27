package me.tearsmilk.startyfy.stats;

import java.util.Locale;

/** What players are compared by. */
public enum Kind {

    BALANCE, RUBIES, KILLS, DEATHS, PLAYTIME;

    public final String id = name().toLowerCase(Locale.ROOT);

    /** Null when there is no such one. */
    public static Kind of(String word) {
        if ("amethysts".equalsIgnoreCase(word) || "amethyst".equalsIgnoreCase(word)) {
            return RUBIES; // their new name
        }
        for (Kind k : values()) {
            if (k.id.equalsIgnoreCase(word)) {
                return k;
            }
        }
        return null;
    }
}
