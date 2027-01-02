package me.tearsmilk.eventyfy.event;

import java.util.Locale;

/** The events of the plugin. Each has its own file with kinds and its own {@link Play}. */
public enum EventType {
    VOLCANO("volcanoes.yml", "volcanoes"),
    TREE("trees.yml", "trees");

    /** Where the kinds are described. */
    public final String file;
    /** The block of the file they are in. */
    public final String block;

    EventType(String file, String block) {
        this.file = file;
        this.block = block;
    }

    /** For config, texts and commands: "tree". */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Any case; null when there is no such event. */
    /** For the console: "Volcano". */
    public String title() {
        return name().charAt(0) + key().substring(1);
    }

    public static EventType of(String key) {
        for (EventType e : values()) {
            if (e.name().equalsIgnoreCase(key)) {
                return e;
            }
        }
        return null;
    }
}
