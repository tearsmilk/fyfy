package me.tearsmilk.startyfy.claims;

import java.util.Locale;

/** What can be allowed or forbidden in a claim. Members may always do the things of the first group. */
public enum Flag {

    /** Things strangers may do. */
    BUILD(false, true), USE(false, true), CHESTS(false, true), ANIMALS(false, true), VEHICLES(false, true),
    ENTRY(true, true), PEARLS(true, true), PICKUP(true, true),

    /** Things that happen, to everybody. */
    PVP(true, false), MONSTERS(true, false), EXPLOSIONS(false, false), FIRE(false, false), MOB_GRIEF(false, false),
    LEAVES(true, false), HUNGER(true, false),

    /** Texts. */
    GREETING, FAREWELL;

    /** In a claim where nobody has changed it and the settings say nothing. */
    public final boolean byDefault;
    /** Only strangers are asked. */
    public final boolean strangers;
    public final boolean text;
    /** As it is written in files, commands and texts. */
    public final String id = name().toLowerCase(Locale.ROOT).replace('_', '-');

    Flag(boolean byDefault, boolean strangers) {
        this.byDefault = byDefault;
        this.strangers = strangers;
        this.text = false;
    }

    Flag() {
        this.byDefault = true;
        this.strangers = false;
        this.text = true;
    }

    public static Flag of(String word) {
        for (Flag f : values()) {
            if (f.id.equals(word.toLowerCase(Locale.ROOT).replace('_', '-'))) {
                return f;
            }
        }
        return null;
    }
}
