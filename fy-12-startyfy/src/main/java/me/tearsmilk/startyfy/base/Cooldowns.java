package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** When a player may do something again. Survives a restart. */
final class Cooldowns {

    private final StartyFyPlugin plugin;
    private final LineStore store;
    private final Map<String, Long> until = new ConcurrentHashMap<>();

    Cooldowns(StartyFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        store = new LineStore(new File(plugin.getDataFolder(), "data/cooldowns.txt"));
        long now = System.currentTimeMillis();
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            try {
                long t = Long.parseLong(e.getValue()[0]);
                if (t > now) {
                    until.put(e.getKey(), t);
                } else {
                    store.remove(e.getKey());
                }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException x) {
                plugin.getLogger().warning("data/cooldowns.txt: a wrong line for " + e.getKey());
            }
        }
    }

    /** Seconds, 0 = now. */
    long left(UUID who, String what) {
        long t = until.getOrDefault(who + "/" + what, 0L) - System.currentTimeMillis();
        return t <= 0 ? 0 : t / 1000 + 1;
    }

    /** Starts the pause. @return false when one is running still */
    boolean start(UUID who, String what, long seconds) {
        long now = System.currentTimeMillis();
        boolean[] ok = new boolean[1];
        String key = who + "/" + what;
        long next = seconds >= Long.MAX_VALUE / 2000 ? Long.MAX_VALUE / 2 : now + seconds * 1000;
        until.compute(key, (k, t) -> {
            ok[0] = t == null || t <= now;
            return ok[0] ? next : t;
        });
        if (ok[0] && seconds > 0) {
            plugin.io(() -> {
                try {
                    store.put(key, String.valueOf(next));
                } catch (IOException e) {
                    plugin.trouble("data/cooldowns.txt", e);
                }
            });
        }
        return ok[0];
    }

    void clear(UUID who, String what) {
        if (until.remove(who + "/" + what) != null) {
            plugin.io(() -> {
                try {
                    store.remove(who + "/" + what);
                } catch (IOException e) {
                    plugin.trouble("data/cooldowns.txt", e);
                }
            });
        }
    }
}
