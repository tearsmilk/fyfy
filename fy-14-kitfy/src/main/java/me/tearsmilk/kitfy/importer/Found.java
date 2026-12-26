package me.tearsmilk.kitfy.importer;

import me.tearsmilk.kitfy.kit.Kits;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kits of another plugin, read and not written anywhere yet. */
public final class Found {

    public static final class One {
        public final String id;
        /** For kits/NAME.yml, in the order of the file. */
        public final Map<String, Object> settings = new LinkedHashMap<>();
        public final List<Kits.Slot> items = new ArrayList<>();
        /** What was not understood. */
        public final List<String> notes = new ArrayList<>();

        One(String id) {
            this.id = id;
        }
    }

    /** When somebody claimed a kit last, or when he may claim it again. */
    public static final class Used {
        public final java.util.UUID player;
        public final String kit;
        /** Milliseconds since 1970. */
        public final long time;

        Used(java.util.UUID player, String kit, long time) {
            this.player = player;
            this.kit = kit;
            this.time = time;
        }
    }

    public final List<One> kits = new ArrayList<>();
    public final List<Used> used = new ArrayList<>();
    /** About the whole of it. */
    public final List<String> notes = new ArrayList<>();
}
