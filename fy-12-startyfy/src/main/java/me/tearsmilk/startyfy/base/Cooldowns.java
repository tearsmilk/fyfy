package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Records;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.UUID;

/** When a player may do something again. Survives a restart. */
final class Cooldowns {

    private final StartyFyPlugin plugin;
    private final Records until;

    Cooldowns(StartyFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        until = new Records(new File(plugin.getDataFolder(), "data/cooldowns.txt"),
                key -> plugin.getLogger().warning("data/cooldowns.txt: a wrong line for " + key));
        long now = System.currentTimeMillis();
        for (UUID id : until.players()) {
            for (String what : new ArrayList<>(until.look(id).keySet())) {
                if (time(until.look(id).get(what)) <= now) {
                    until.of(id).remove(what);
                    until.write(id, what);
                }
            }
        }
    }

    void move(UUID from, UUID to) throws IOException {
        until.move(from, to);
    }

    private static long time(String[] f) {
        try {
            return f == null || f.length == 0 ? 0 : Long.parseLong(f[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Seconds, 0 = now. */
    long left(UUID who, String what) {
        long t = time(until.look(who).get(what)) - System.currentTimeMillis();
        return t <= 0 ? 0 : t / 1000 + 1;
    }

    /** Starts the pause. @return false when one is running still */
    boolean start(UUID who, String what, long seconds) {
        long now = System.currentTimeMillis();
        boolean[] ok = new boolean[1];
        long next = seconds >= Long.MAX_VALUE / 2000 ? Long.MAX_VALUE / 2 : now + seconds * 1000;
        until.of(who).compute(what, (k, t) -> {
            ok[0] = time(t) <= now;
            return ok[0] ? new String[] {String.valueOf(next)} : t;
        });
        if (ok[0] && seconds > 0) {
            write(who, what);
        }
        return ok[0];
    }

    void clear(UUID who, String what) {
        if (until.of(who).remove(what) != null) {
            write(who, what);
        }
    }

    private void write(UUID who, String what) {
        plugin.io(() -> {
            try {
                until.write(who, what);
            } catch (IOException e) {
                plugin.trouble("data/cooldowns.txt", e);
            }
        });
    }
}
