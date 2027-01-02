package me.tearsmilk.yumi.core;

import me.tearsmilk.yumi.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * All players with something of their own. The file is journal and store in one: every change is a line that says when,
 * who, what, and everything the player has after it; the last line of a player counts. A change that cannot be written
 * does not happen. No Bukkit.
 *
 * <pre>TIME by what UUID name groups permissions [UUID that has become this one] .</pre>
 */
public final class Book {

    private static final String END = "\t.";
    /** From so many lines on the journal is put aside at the start and a new one begins. */
    private static final int LONG = 20_000;

    private final File file;
    private final Map<UUID, Person> all = new HashMap<>();
    private final Map<String, UUID> ids = new HashMap<>();
    private FileOutputStream out;
    private boolean unsynced;
    /** Nothing ends before this. */
    private long next = Long.MAX_VALUE;

    /** @throws IOException when the file is there and cannot be read: then nothing may be changed */
    public Book(File file, Logger logger) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParentFile().toPath());
        byte[] text = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int whole = text.length;
        while (whole > 0 && text[whole - 1] != '\n') {
            whole--;
        }
        boolean unended = whole < text.length;
        if (unended && !new String(text, whole, text.length - whole, StandardCharsets.UTF_8).endsWith(END)) {
            try (FileOutputStream half = new FileOutputStream(file, true)) { // the server died in the middle of it, so it has not happened
                half.getChannel().truncate(whole);
            }
            text = Arrays.copyOf(text, whole);
            unended = false;
        }
        int lines = 0;
        int bad = 0;
        for (String line : new String(text, StandardCharsets.UTF_8).split("\r?\n")) {
            if (!line.isEmpty() && !line.startsWith("#")) {
                lines++;
                bad += read(line) ? 0 : 1;
            }
        }
        if (bad > 0) {
            File copy = new File(file.getPath() + ".broken");
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if (lines > LONG && lines > all.size() * 4) {
            File old = new File(file.getParentFile(), "old/players-" + System.currentTimeMillis() + ".txt");
            Files.createDirectories(old.getParentFile().toPath());
            Files.copy(file.toPath(), old.toPath());
            StringBuilder b = new StringBuilder();
            all.forEach((id, p) -> b.append(line("-", "carried over from " + old.getName(), id, p, null)));
            SafeFile.write(file, b.toString());
            unended = false;
        }
        out = new FileOutputStream(file, true);
        if (unended) {
            out.write('\n'); // only the line break is missing
        }
        all.values().forEach(p -> next = Math.min(next, p.next()));
    }

    private boolean read(String line) {
        String[] f = line.split("\t", -1);
        if (!line.endsWith(END) || f.length < 8 || f.length > 9) {
            return false;
        }
        try {
            UUID id = UUID.fromString(f[3]);
            UUID old = f.length == 9 ? UUID.fromString(f[7]) : null;
            Person p = Person.read(f[4], f[5], f[6]);
            if (old != null) {
                all.remove(old);
            }
            keep(id, p);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void keep(UUID id, Person p) {
        if (p.empty()) {
            all.remove(id);
        } else {
            all.put(id, p);
        }
        if (!p.name.isEmpty()) {
            ids.put(p.name.toLowerCase(Locale.ROOT), id);
        }
    }

    private static String clean(String text) {
        String t = text == null ? "" : text.replaceAll("[\\t\\r\\n]", " ").trim();
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    private static String line(String by, String what, UUID id, Person p, UUID old) {
        return System.currentTimeMillis() + "\t" + clean(by) + "\t" + clean(what) + "\t" + id + "\t" + clean(p.name) + "\t" + p.groupsText() + "\t" + p.nodesText() + (old == null ? "" : "\t" + old) + END + "\n";
    }

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException("closed");
        }
        long before = file.length();
        try {
            out.write(line.getBytes(StandardCharsets.UTF_8)); // with the system: a killed server does not lose it
            unsynced = true;
        } catch (IOException e) {
            out.getChannel().truncate(before); // a full disk: half a line must not stay
            throw e;
        }
    }

    /** As it was written down, also with what has ended since. Never null. */
    public synchronized Person get(UUID id) {
        return all.getOrDefault(id, Person.NOBODY);
    }

    /** Null when nobody with this name ever had something. */
    public synchronized UUID find(String name) {
        return ids.get(name.toLowerCase(Locale.ROOT));
    }

    public synchronized Map<UUID, Person> all() {
        return new HashMap<>(all);
    }

    /** @throws IOException then nothing has changed */
    public synchronized void put(UUID id, Person p, String by, String what) throws IOException {
        write(line(by, what, id, p, null));
        keep(id, p);
        next = Math.min(next, p.next());
    }

    /** Everything of the old UUID belongs to the new one, on the disk when this returns. A second time nothing changes. */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        Person mine = all.get(from);
        if (from.equals(to) || mine == null) {
            sync();
            return false;
        }
        Person both = mine.and(get(to));
        write(line("-", "another UUID", to, both, from));
        all.remove(from);
        keep(to, both);
        sync();
        return true;
    }

    /** Whose something has ended by now. Cheap when there is nobody. */
    public synchronized Map<UUID, Person> ended(long now) {
        Map<UUID, Person> out = new HashMap<>();
        if (now < next) {
            return out;
        }
        next = Long.MAX_VALUE;
        all.forEach((id, p) -> {
            if (p.next() <= now) {
                out.put(id, p);
            }
            next = Math.min(next, p.next());
        });
        return out;
    }

    /** So that also a power cut loses nothing of what was written before. */
    public synchronized void sync() throws IOException {
        if (unsynced && out != null) {
            out.getFD().sync();
            unsynced = false;
        }
    }

    public synchronized void close() throws IOException {
        if (out != null) {
            try {
                sync();
            } finally {
                out.close();
                out = null;
            }
        }
    }
}
