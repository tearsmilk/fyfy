package me.tearsmilk.meteorfy.meteor;

import java.util.Locale;

/** Names are in messages_*.yml, chances in config.yml. */
public enum Rarity {
    COMMON, RARE, EPIC, MYTHIC, LEGENDARY;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
