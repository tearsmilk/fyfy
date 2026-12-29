package me.tearsmilk.systematic.title;

import me.tearsmilk.systematic.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Who owns which copy of which title, and which copies are tags (items). Journal and store in one: every change is one line,
 * written before it counts. A copy is either in a collection or a tag, never both: a tag counts only while its copy is "out",
 * so an item that was duplicated gives a title once. No Bukkit.
 *
 * <pre>
 * ADD id uuid name title reason     a new copy in his collection
 * TAG id uuid token                 it is becoming a tag with a new token: only an item with this token counts
 * OUT id                            the item is saved in his inventory: the copy lives as a tag
 * BACK id                           the item never arrived (a crash): the copy is in his collection again
 * USE id uuid name                  a tag was used: the copy is in the collection of whoever used it
 * ACTIVE uuid id                    his active title, 0 = none
 * DEL id reason                     gone (an admin)
 * OWNER id uuid name reason         a tag is with another player now (his inventory, a purchase): it is his after a wipe
 * RETURN id reason                  a wipe: the copy is in the collection of the last owner again, its tag is dead
 * MOVE from to                      a new id for the same player
 * </pre>
 */
public final class TitleBook {

    public enum State { IN, PENDING, OUT }

    /**
     * @param time  when he got it, for the order "newest first"
     * @param token of its present tag: a tag item counts only with this one, so older items of the same copy stay dead
     */
    public record Copy(long id, UUID owner, String title, State state, long time, long token) {
        Copy with(UUID who, State now) {
            return new Copy(id, who, title, now, time, token);
        }
    }

    private static final String END = "\t.";
    private static final int LONG = 20_000;

    private final File file;
    private final Map<Long, Copy> copies = new LinkedHashMap<>();
    private final Map<UUID, Long> active = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private long last;
    private FileOutputStream out;

    /** @throws IOException when the file is there and cannot be read: then nothing may be changed */
    public TitleBook(File file, Logger logger) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParentFile().toPath());
        byte[] text = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int whole = text.length;
        while (whole > 0 && text[whole - 1] != '\n') {
            whole--;
        }
        boolean unended = whole < text.length;
        if (unended && !new String(text, whole, text.length - whole, StandardCharsets.UTF_8).endsWith(END)) {
            try (FileOutputStream half = new FileOutputStream(file, true)) { // the server died in the middle of it: it has not happened
                half.getChannel().truncate(whole);
            }
            text = Arrays.copyOf(text, whole);
            unended = false;
        }
        int lines = 0;
        int bad = 0;
        for (String line : new String(text, StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.isEmpty()) {
                continue;
            }
            lines++;
            try {
                if (!line.endsWith(END)) {
                    throw new IllegalArgumentException("no end");
                }
                apply(line.substring(0, line.length() - END.length()).split("\t", -1));
            } catch (RuntimeException e) {
                bad++;
            }
        }
        if (bad > 0) {
            File copy = new File(file.getPath() + ".broken");
            Files.copy(file.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if (lines > LONG) {
            SafeFile.write(file, snapshot());
            unended = false;
        }
        out = new FileOutputStream(file, true);
        if (unended) {
            out.write('\n');
        }
    }

    private static String line(Object... fields) {
        StringBuilder b = new StringBuilder().append(System.currentTimeMillis());
        for (Object f : fields) {
            b.append('\t').append(String.valueOf(f).replaceAll("[\\t\\r\\n]", " ").trim());
        }
        return b.append(END).append('\n').toString();
    }

    /** Written, and then it counts. @throws IOException when it cannot be written: then nothing has changed */
    private void add(Object... fields) throws IOException {
        if (out == null) {
            throw new IOException("closed");
        }
        String line = line(fields);
        String[] f = line.substring(0, line.length() - END.length() - 1).split("\t", -1);
        long before = file.length();
        try {
            out.write(line.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync(); // rare, and a title may be worth a lot
        } catch (IOException e) {
            try {
                out.getChannel().truncate(before);
            } catch (IOException ignored) {
                // the half line stays: at the next start it is the last one and is cut off
            }
            try {
                out.close();
            } finally {
                out = null; // nothing more is written behind it until a start has repaired the file
            }
            throw e;
        }
        apply(f);
    }

    private static UUID id(String text) {
        return UUID.fromString(text);
    }

    private Copy copy(String id) {
        Copy c = copies.get(Long.parseLong(id));
        if (c == null) {
            throw new IllegalArgumentException("no copy " + id);
        }
        return c;
    }

    private void apply(String[] f) {
        long time = Long.parseLong(f[0]);
        switch (f[1]) {
            case "ADD" -> {
                long n = Long.parseLong(f[2]);
                if (copies.containsKey(n)) {
                    throw new IllegalArgumentException("copy " + n + " exists");
                }
                copies.put(n, new Copy(n, id(f[3]), f[5], State.IN, time, 0));
                name(f[3], f[4]);
                last = Math.max(last, n);
            }
            case "TAG" -> {
                Copy c = copy(f[2]);
                if (c.state != State.IN || !c.owner.equals(id(f[3]))) {
                    throw new IllegalArgumentException("not his");
                }
                copies.put(c.id, new Copy(c.id, c.owner, c.title, State.PENDING, c.time, f.length > 4 ? Long.parseLong(f[4]) : 0));
                active.remove(c.owner, c.id);
            }
            case "OUT" -> {
                Copy c = copy(f[2]);
                if (c.state != State.PENDING) {
                    throw new IllegalArgumentException("not on its way");
                }
                copies.put(c.id, c.with(c.owner, State.OUT));
            }
            case "BACK" -> {
                Copy c = copy(f[2]);
                if (c.state != State.PENDING) {
                    throw new IllegalArgumentException("not on its way");
                }
                copies.put(c.id, c.with(c.owner, State.IN));
            }
            case "USE" -> {
                Copy c = copy(f[2]);
                if (c.state == State.IN) {
                    throw new IllegalArgumentException("used already");
                }
                copies.put(c.id, new Copy(c.id, id(f[3]), c.title, State.IN, time, c.token));
                name(f[3], f[4]);
            }
            case "ACTIVE" -> {
                long n = Long.parseLong(f[3]);
                if (n == 0) {
                    active.remove(id(f[2]));
                } else {
                    Copy c = copy(f[3]);
                    if (c.state != State.IN || !c.owner.equals(id(f[2]))) {
                        throw new IllegalArgumentException("not his");
                    }
                    active.put(c.owner, n);
                }
            }
            case "OWNER" -> {
                Copy c = copy(f[2]);
                if (c.state == State.IN) {
                    throw new IllegalArgumentException("no tag");
                }
                copies.put(c.id, c.with(id(f[3]), c.state));
                name(f[3], f[4]);
            }
            case "RETURN" -> {
                Copy c = copy(f[2]);
                if (c.state == State.IN) {
                    throw new IllegalArgumentException("no tag");
                }
                copies.put(c.id, c.with(c.owner, State.IN));
            }
            case "DEL" -> {
                Copy c = copies.remove(Long.parseLong(f[2]));
                if (c != null && c.owner != null) {
                    active.remove(c.owner, c.id);
                }
            }
            case "MOVE" -> {
                UUID from = id(f[2]);
                UUID to = id(f[3]);
                copies.replaceAll((k, c) -> from.equals(c.owner) ? c.with(to, c.state) : c);
                Long a = active.remove(from);
                if (a != null) {
                    active.put(to, a);
                }
                String name = names.remove(from);
                if (name != null) {
                    names.putIfAbsent(to, name);
                }
            }
            case "=LAST" -> last = Math.max(last, Long.parseLong(f[2]));
            case "=COPY" -> { // id owner title state time token
                long n = Long.parseLong(f[2]);
                copies.put(n, new Copy(n, id(f[3]), f[4], State.valueOf(f[5]), Long.parseLong(f[6]), f.length > 7 ? Long.parseLong(f[7]) : 0));
                last = Math.max(last, n);
            }
            case "=NAME" -> names.put(id(f[2]), f[3]);
            default -> throw new IllegalArgumentException(f[1]);
        }
    }

    private void name(String uuid, String name) {
        if (name != null && !name.isEmpty()) {
            names.put(id(uuid), name);
        }
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder(line("=LAST", last));
        names.forEach((k, v) -> b.append(line("=NAME", k, v)));
        copies.values().forEach(c -> b.append(line("=COPY", c.id, c.owner, c.title, c.state, c.time, c.token)));
        active.forEach((k, v) -> b.append(line("ACTIVE", k, v)));
        return b.toString();
    }

    // ---------------------------------------------------------------- what the mechanic asks and does

    /** A new copy in his collection. @return its id */
    public synchronized long add(UUID who, String name, String title, String reason) throws IOException {
        long n = last + 1;
        add("ADD", n, who, name == null ? "" : name, title, reason == null ? "" : reason);
        return n;
    }

    /** His copies in his collection, the oldest first. */
    public synchronized List<Copy> collection(UUID who) {
        List<Copy> all = new ArrayList<>();
        for (Copy c : copies.values()) {
            if (c.state == State.IN && who.equals(c.owner)) {
                all.add(c);
            }
        }
        return all;
    }

    public synchronized Copy get(long id) {
        return copies.get(id);
    }

    /** The id of his active copy, 0 = none. */
    public synchronized long active(UUID who) {
        return active.getOrDefault(who, 0L);
    }

    /** @param id 0 = none. @return false when it is not a copy in his collection */
    public synchronized boolean activate(UUID who, long id) throws IOException {
        if (id != 0) {
            Copy c = copies.get(id);
            if (c == null || c.state != State.IN || !who.equals(c.owner)) {
                return false;
            }
        }
        if (active(who) == id) {
            return true;
        }
        add("ACTIVE", who, id);
        return true;
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** The first step of making a tag. @return its new token, 0 when it is not a copy in his collection */
    public synchronized long tag(UUID who, long id) throws IOException {
        Copy c = copies.get(id);
        if (c == null || c.state != State.IN || !who.equals(c.owner)) {
            return 0;
        }
        long token;
        do {
            token = RANDOM.nextLong();
        } while (token == 0 || token == c.token);
        add("TAG", id, who, token);
        return token;
    }

    /** Whether an item with this copy and token is the present tag of the copy. */
    private boolean valid(Copy c, long token) {
        return c != null && c.state != State.IN && c.token == token;
    }

    /** The item is saved: the second step. */
    public synchronized void out(long id) throws IOException {
        Copy c = copies.get(id);
        if (c != null && c.state == State.PENDING) {
            add("OUT", id);
        }
    }

    /** The item never arrived. */
    public synchronized void back(long id) throws IOException {
        Copy c = copies.get(id);
        if (c != null && c.state == State.PENDING) {
            add("BACK", id);
        }
    }

    /** Copies of his that were on their way to his inventory when the server died. */
    public synchronized List<Copy> pending(UUID who) {
        List<Copy> all = new ArrayList<>();
        for (Copy c : copies.values()) {
            if (c.state == State.PENDING && who.equals(c.owner)) {
                all.add(c);
            }
        }
        return all;
    }

    /**
     * A tag is used: its copy goes into his collection.
     *
     * @return false when the copy is no tag any more (used already, the item is a duplicate) or does not exist
     */
    public synchronized boolean use(long id, long token, UUID who, String name) throws IOException {
        Copy c = copies.get(id);
        if (!valid(c, token)) {
            return false;
        }
        add("USE", id, who, name == null ? "" : name);
        return true;
    }

    /** Whether an item with this copy id counts as a tag. */
    public synchronized boolean isOut(long id, long token) {
        return valid(copies.get(id), token);
    }

    /**
     * The tag of this copy is with another player now.
     *
     * @return false when the copy is no tag (any more); true also when he was the owner already
     */
    public synchronized boolean owner(long id, long token, UUID who, String name, String reason) throws IOException {
        Copy c = copies.get(id);
        if (!valid(c, token)) {
            return false;
        }
        if (!who.equals(c.owner)) {
            add("OWNER", id, who, name == null ? "" : name, reason == null ? "" : reason);
        }
        return true;
    }

    /** Every copy that is a tag now, wherever the item is. */
    public synchronized List<Copy> outstanding() {
        List<Copy> all = new ArrayList<>();
        for (Copy c : copies.values()) {
            if (c.state != State.IN) {
                all.add(c);
            }
        }
        return all;
    }

    /** After a wipe: every tag copy goes back into the collection of its last owner, and the items are dead. @return how many */
    public synchronized int returnAll(String reason) throws IOException {
        List<Copy> all = outstanding();
        for (Copy c : all) {
            add("RETURN", c.id, reason == null ? "" : reason);
        }
        return all.size();
    }

    public synchronized String name(UUID who) {
        return names.getOrDefault(who, who.toString());
    }

    public synchronized void delete(long id, String reason) throws IOException {
        if (copies.containsKey(id)) {
            add("DEL", id, reason == null ? "" : reason);
        }
    }

    /** A new id for the same player. @return false when there is nothing of the old one */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        boolean any = !from.equals(to) && (active.containsKey(from) || copies.values().stream().anyMatch(c -> from.equals(c.owner)));
        if (any) {
            add("MOVE", from, to);
        }
        return any;
    }

    public synchronized void close() throws IOException {
        if (out != null) {
            out.close();
            out = null;
        }
    }
}
