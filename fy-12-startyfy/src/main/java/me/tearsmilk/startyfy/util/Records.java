package me.tearsmilk.startyfy.util;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;

/**
 * Records of players in a {@link LineStore}: the key is UUID/WORD, or only the UUID when each has one record (the word is
 * empty then). The memory leads and {@link #write} brings the disk to it, so the order of late writes does not matter.
 */
public final class Records {

    /** "moved/FROM" = the other one has everything already, only the old records are to be removed. */
    private static final String MOVED = "moved/";

    private final LineStore store;
    private final Map<UUID, Map<String, String[]>> all = new ConcurrentHashMap<>();
    private final Set<UUID> copied = new HashSet<>();
    /** For tests: after every write of a move. */
    Runnable step = () -> { };

    /** @param wrong gets the keys that nobody can read */
    public Records(File file, Consumer<String> wrong) throws IOException {
        store = new LineStore(file);
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            String key = e.getKey();
            try {
                if (key.startsWith(MOVED)) {
                    copied.add(UUID.fromString(key.substring(MOVED.length())));
                } else {
                    int cut = key.indexOf('/');
                    UUID id = UUID.fromString(cut < 0 ? key : key.substring(0, cut));
                    of(id).put(cut < 0 ? "" : key.substring(cut + 1), e.getValue());
                }
            } catch (IllegalArgumentException x) {
                wrong.accept(key);
            }
        }
    }

    /** What he has, by word. Safe for all threads; after a change call {@link #write}. */
    public Map<String, String[]> of(UUID id) {
        return all.computeIfAbsent(id, k -> new ConcurrentSkipListMap<>());
    }

    /** Never null; an unknown player is not remembered for the question. */
    public Map<String, String[]> look(UUID id) {
        return all.getOrDefault(id, Collections.emptyMap());
    }

    public Set<UUID> players() {
        return all.keySet();
    }

    private static String key(UUID id, String word) {
        return word.isEmpty() ? id.toString() : id + "/" + word;
    }

    /** The disk has what the memory has now for this word. */
    public synchronized void write(UUID id, String word) throws IOException {
        String[] now = look(id).get(word);
        if (now == null) {
            store.remove(key(id, word));
        } else {
            store.put(key(id, word), now);
        }
    }

    /**
     * Everything of "from" belongs to "to", what that one had is gone. On the disk when it returns. After a crash or an
     * error it can be called again; nothing changes when "from" has nothing.
     *
     * @param both which record stays when both have the word (old one of "from", then of "to")
     */
    public synchronized void move(UUID from, UUID to, BinaryOperator<String[]> both) throws IOException {
        Map<String, String[]> mine = look(from);
        if (from.equals(to) || mine.isEmpty() && !copied.contains(from)) {
            return;
        }
        Map<String, String[]> his = of(to);
        if (!copied.contains(from)) {
            for (String word : new TreeSet<>(his.keySet())) {
                if (!mine.containsKey(word)) {
                    store.remove(key(to, word));
                    his.remove(word);
                    step.run();
                }
            }
            for (Map.Entry<String, String[]> e : mine.entrySet()) {
                String[] old = his.get(e.getKey());
                String[] next = old == null ? e.getValue() : both.apply(e.getValue(), old);
                store.put(key(to, e.getKey()), next);
                his.put(e.getKey(), next);
                step.run();
            }
            if (mine.size() > 1) { // else a half removed rest would look like all he has
                store.put(MOVED + from, to.toString());
                copied.add(from);
                step.run();
            }
        }
        List<String> words = new ArrayList<>(mine.keySet());
        for (String word : words) {
            store.remove(key(from, word));
            mine.remove(word);
            step.run();
        }
        if (copied.contains(from)) {
            store.remove(MOVED + from);
            copied.remove(from);
            step.run();
        }
        all.remove(from, Collections.emptyMap());
    }

    public void move(UUID from, UUID to) throws IOException {
        move(from, to, (mine, his) -> mine);
    }
}
