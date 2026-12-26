package me.tearsmilk.startyfy.skins;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.net.Profiles;
import me.tearsmilk.startyfy.util.LineStore;
import me.tearsmilk.startyfy.util.Skin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Skins of licences: kept on the disk, asked from the official service only when they are missing or old. */
final class Wardrobe {

    /** The service cannot be asked now. */
    static final class Busy extends RuntimeException {
        Busy() {
            super(null, null, false, false);
        }
    }

    private static final class Entry {
        /** null = this licence does not exist, or has no skin */
        final Skin skin;
        final long time;

        Entry(Skin skin, long time) {
            this.skin = skin;
            this.time = time;
        }
    }

    private final StartyFyPlugin plugin;
    private final LineStore store;
    private final Map<String, Entry> known = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Skin>> asked = new ConcurrentHashMap<>();
    private final Deque<Long> questions = new ArrayDeque<>();
    private volatile long pause;
    volatile long keepMillis;
    volatile int perMinute;

    Wardrobe(StartyFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        store = new LineStore(new File(plugin.getDataFolder(), "data/skin-cache.txt"));
        store.load().forEach((key, f) -> {
            try {
                known.put(key, new Entry(f[1].isEmpty() ? null : new Skin(f[1], f[2]), Long.parseLong(f[0])));
            } catch (RuntimeException e) {
                plugin.getLogger().fine("skin-cache.txt: " + key); // it is asked again
            }
        });
    }

    static boolean isName(String name) {
        return name.matches("[A-Za-z0-9_]{2,16}");
    }

    /** @return the skin when it is known without a question, even an old one */
    Skin now(String key) {
        Entry e = known.get(key.toLowerCase(Locale.ROOT));
        return e == null ? null : e.skin;
    }

    /**
     * @param key a name, or the id of a licence as text
     * @param anew ask even when the answer is known
     * @return null inside = there is no such skin; ends with {@link Busy} when the service cannot answer and nothing is known
     */
    CompletableFuture<Skin> find(String key, boolean anew) {
        String k = key.toLowerCase(Locale.ROOT);
        Entry e = known.get(k);
        long now = System.currentTimeMillis();
        long keep = e != null && e.skin == null ? Math.min(keepMillis, 3_600_000L) : keepMillis;
        if (e != null && now - e.time < (anew ? 60_000L : keep)) { // the service itself answers the same for a minute
            return CompletableFuture.completedFuture(e.skin);
        }
        boolean id = k.length() == 36;
        if (!id && !isName(k)) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Skin> mine = new CompletableFuture<>();
        CompletableFuture<Skin> other = asked.putIfAbsent(k, mine);
        if (other != null) {
            return other;
        }
        Runnable question = () -> {
            try {
                Skin skin = ask(k, id);
                long time = System.currentTimeMillis();
                known.put(k, new Entry(skin, time));
                plugin.io(() -> {
                    try {
                        store.put(k, String.valueOf(time), skin == null ? "" : skin.value, skin == null ? "" : skin.signature);
                    } catch (IOException x) {
                        plugin.trouble("data/skin-cache.txt", x);
                    }
                });
                asked.remove(k, mine);
                mine.complete(skin);
            } catch (IOException | Busy x) {
                if (x instanceof Profiles.Down) { // full, or it does not answer: everybody would wait for it
                    pause = System.currentTimeMillis() + (((Profiles.Down) x).busy ? 60_000 : 20_000);
                }
                asked.remove(k, mine);
                if (e != null && e.skin != null) {
                    mine.complete(e.skin); // an old one is better than none
                } else {
                    mine.completeExceptionally(x instanceof Busy ? x : new Busy());
                }
            } catch (RuntimeException | LinkageError x) {
                asked.remove(k, mine);
                mine.completeExceptionally(new Busy());
                plugin.trouble("Skin of " + k, x);
            }
        };
        try {
            plugin.net(question);
        } catch (java.util.concurrent.RejectedExecutionException x) {
            asked.remove(k, mine);
            mine.completeExceptionally(new Busy());
        }
        return mine;
    }

    private Skin ask(String key, boolean id) throws IOException {
        permit(id ? 1 : 2);
        UUID licence = id ? UUID.fromString(key) : null;
        if (licence == null) {
            Profiles.Profile p = Profiles.byName(key);
            if (p == null) {
                return null;
            }
            licence = p.id;
        }
        Profiles.Profile p = Profiles.byId(licence);
        return p == null ? null : p.skin;
    }

    private void permit(int count) {
        long now = System.currentTimeMillis();
        synchronized (questions) {
            while (!questions.isEmpty() && now - questions.peek() > 60_000) {
                questions.poll();
            }
            if (now < pause || questions.size() + count > perMinute) {
                throw new Busy();
            }
            for (int i = 0; i < count; i++) {
                questions.add(now);
            }
        }
    }
}
