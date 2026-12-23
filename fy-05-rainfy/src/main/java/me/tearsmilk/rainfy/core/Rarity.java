package me.tearsmilk.rainfy.core;

import java.util.Locale;

/** Chances are in config.yml, names in the language file. */
public enum Rarity {
    COMMON, RARE, EPIC, MYTHIC, LEGENDARY;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Rarity byKey(String key) {
        for (Rarity r : values()) {
            if (r.name().equalsIgnoreCase(key)) {
                return r;
            }
        }
        return null;
    }
}
