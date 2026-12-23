package me.tearsmilk.startyfy.chat;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who may not write. Survives a restart. */
final class Mutes {

    static final class Mute {
        /** Long.MAX_VALUE = until it is taken back */
        final long until;
        final String by;
        final String why;

        Mute(long until, String by, String why) {
            this.until = until;
            this.by = by;
            this.why = why;
        }
    }

    private final StartyFyPlugin plugin;
    private final LineStore store;
    private final Map<UUID, Mute> all = new ConcurrentHashMap<>();

    Mutes(StartyFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        store = new LineStore(new File(plugin.getDataFolder(), "data/mutes.txt"));
        store.load().forEach((id, f) -> {
            try {
                all.put(UUID.fromString(id), new Mute(Long.parseLong(f[0]), f[1], f[2]));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("data/mutes.txt: a wrong line for " + id);
            }
        });
    }

    Mute of(UUID id) {
        Mute m = all.get(id);
        if (m != null && m.until < System.currentTimeMillis()) {
            remove(id);
            return null;
        }
        return m;
    }

    void put(UUID id, Mute m) {
        all.put(id, m);
        plugin.io(() -> {
            try {
                store.put(id.toString(), String.valueOf(m.until), m.by, m.why);
            } catch (IOException e) {
                plugin.trouble("data/mutes.txt", e);
            }
        });
    }

    boolean remove(UUID id) {
        if (all.remove(id) == null) {
            return false;
        }
        plugin.io(() -> {
            try {
                store.remove(id.toString());
            } catch (IOException e) {
                plugin.trouble("data/mutes.txt", e);
            }
        });
        return true;
    }
}
