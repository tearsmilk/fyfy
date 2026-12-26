package me.tearsmilk.startyfy.chat;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.identity.Identities;
import me.tearsmilk.startyfy.util.Records;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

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

    private final UnaryOperator<UUID> previous;
    private final Executor disk;
    private final Consumer<IOException> trouble;
    private final Records all;

    Mutes(StartyFyPlugin plugin) throws IOException {
        this(new Records(new File(plugin.getDataFolder(), "data/mutes.txt"),
                key -> plugin.getLogger().warning("data/mutes.txt: a wrong line for " + key)),
                id -> before(plugin.identities(), id), plugin::io, e -> plugin.trouble("data/mutes.txt", e));
    }

    Mutes(Records all, UnaryOperator<UUID> previous, Executor disk, Consumer<IOException> trouble) {
        this.all = all;
        this.previous = previous;
        this.disk = disk;
        this.trouble = trouble;
    }

    /** The UUID he had, unless it is somebody else's by now: a licence can be bound to another name later. */
    private static UUID before(Identities ids, UUID id) {
        UUID before = ids.previous(id);
        return before != null && id.equals(ids.current(before)) ? before : null;
    }

    /** The longer one stays: nobody gets rid of a mute with another UUID. */
    void move(UUID from, UUID to) throws IOException {
        all.move(from, to, Mutes::longer);
    }

    static String[] longer(String[] a, String[] b) {
        Mute x = read(a);
        Mute y = read(b);
        return x == null || y != null && y.until > x.until ? b : a;
    }

    private static Mute read(String[] f) {
        try {
            return f == null ? null : new Mute(Long.parseLong(f[0]), f[1], f[2]);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    Mute of(UUID id) {
        Mute m = one(id);
        UUID before = previous.apply(id);
        Mute old = before == null ? null : one(before); // given in the moment in which he got his other UUID
        return m == null || old != null && old.until > m.until ? old : m;
    }

    private Mute one(UUID id) {
        Mute m = read(all.look(id).get(""));
        if (m != null && m.until < System.currentTimeMillis()) {
            drop(id);
            return null;
        }
        return m;
    }

    void put(UUID id, Mute m) {
        all.of(id).put("", new String[] {String.valueOf(m.until), m.by, m.why});
        write(id);
        UUID before = previous.apply(id);
        if (before != null) {
            drop(before); // the newest word counts
        }
    }

    boolean remove(UUID id) {
        UUID before = previous.apply(id);
        return drop(id) | (before != null && drop(before));
    }

    private boolean drop(UUID id) {
        if (all.of(id).remove("") == null) {
            return false;
        }
        write(id);
        return true;
    }

    private void write(UUID id) {
        disk.execute(() -> {
            try {
                all.write(id, "");
            } catch (IOException e) {
                trouble.accept(e);
            }
        });
    }
}
