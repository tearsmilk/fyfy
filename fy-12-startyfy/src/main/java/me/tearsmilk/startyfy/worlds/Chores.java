package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What has to be done with folders of worlds while no world is loaded: at the next start, before the server loads them.
 * Every one can be done again after a crash. data/world-chores.txt: number, what, from, to.
 */
public final class Chores {

    static final String COPY = "copy";
    static final String REMOVE = "remove";

    private final LineStore store;
    private final File backups;

    Chores(File dataFolder) {
        store = new LineStore(new File(dataFolder, "data/world-chores.txt"));
        backups = new File(dataFolder, "world-backup");
    }

    /** @param from the folder with the map */
    void copy(File from, File to) throws IOException {
        add(COPY, from.getAbsolutePath(), to.getAbsolutePath());
    }

    /** @param keep whether the folder goes to world-backup instead of nowhere */
    void remove(File folder, boolean keep) throws IOException {
        add(REMOVE, folder.getAbsolutePath(), keep ? "keep" : "");
    }

    private synchronized void add(String... line) throws IOException {
        long n = 1;
        for (String key : store.load().keySet()) {
            n = Math.max(n, Long.parseLong(key) + 1);
        }
        store.put(String.format("%08d", n), line);
    }

    /** A chore that is not needed any more: the world of that folder is wanted again, or not wanted at all. */
    synchronized void forget(File folder) throws IOException {
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            String[] c = e.getValue();
            if (c[0].equals(REMOVE) ? c[1].equals(folder.getAbsolutePath()) : c[2].equals(folder.getAbsolutePath())) {
                store.remove(e.getKey());
            }
        }
    }

    /** In onLoad, when the server has no world yet. */
    public static void run(File dataFolder, Consumer<String> log) {
        try {
            new Chores(dataFolder).work(log);
        } catch (IOException | RuntimeException e) {
            log.accept("data/world-chores.txt: " + e);
        }
    }

    void work(Consumer<String> log) throws IOException {
        List<String> keys = new ArrayList<>(store.load().keySet());
        keys.sort(null);
        for (String key : keys) {
            String[] c = store.load().get(key);
            try {
                File from = new File(c[1]);
                if (c[0].equals(REMOVE)) {
                    if (from.exists()) {
                        put(from, c.length > 2 && c[2].equals("keep"), log);
                    }
                } else {
                    File to = new File(c[2]);
                    if (!from.isDirectory()) {
                        throw new IOException(from + " is not there");
                    }
                    if (to.exists()) { // the server has begun a new map there
                        put(to, true, log);
                    }
                    Folders.copy(from, to, false);
                    log.accept("The map " + from + " was copied to " + to);
                }
                store.remove(key);
            } catch (IOException | RuntimeException e) {
                log.accept("The world folder could not be done (" + String.join(" ", c) + "), it is tried again at the next start: " + e);
            }
        }
    }

    /** Away with a folder. */
    File put(File folder, boolean keep, Consumer<String> log) throws IOException {
        if (!keep) {
            Folders.delete(folder);
            log.accept("The world folder " + folder + " was deleted");
            return null;
        }
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new java.util.Date());
        File to = new File(backups, folder.getName() + "_" + stamp);
        for (int i = 2; to.exists(); i++) {
            to = new File(backups, folder.getName() + "_" + stamp + "_" + i);
        }
        Folders.move(folder, to);
        log.accept("The world folder " + folder + " is in " + to + " now");
        return to;
    }
}
