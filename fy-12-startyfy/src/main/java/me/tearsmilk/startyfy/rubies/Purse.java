package me.tearsmilk.startyfy.rubies;

import me.tearsmilk.startyfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * The accounts of the second currency. The file is journal and store in one: every change is a line with who, how much,
 * why and what he has after it; the last line of an account counts. A change that concerns two accounts is one line, so
 * a crash leaves all of it or nothing. A change that cannot be written does not happen. No Bukkit.
 *
 * <pre>TIME by reason UUID name change after [UUID name change after] .</pre>
 */
public final class Purse {

    /** More than this nobody has. */
    public static final long MOST = 1_000_000_000_000L;
    private static final String END = "\t.";
    /** From so many lines on the journal is put aside at the start and a new one begins. */
    private static final int LONG = 20_000;

    private final File file;
    private final Map<UUID, Long> sums = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private FileOutputStream out;
    private boolean unsynced;

    /** @throws IOException when the file is there and cannot be read: then nobody may get or spend anything */
    public Purse(File file, Logger logger) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParentFile().toPath());
        int lines = 0;
        int bad = 0;
        byte[] all = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int whole = all.length;
        while (whole > 0 && all[whole - 1] != '\n') {
            whole--;
        }
        if (whole < all.length && !new String(all, whole, all.length - whole, StandardCharsets.UTF_8).endsWith(END)) {
            try (FileOutputStream half = new FileOutputStream(file, true)) { // the server died in the middle of it, so it has not happened
                half.getChannel().truncate(whole);
            }
            all = java.util.Arrays.copyOf(all, whole);
        }
        for (String line : new String(all, StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            lines++;
            if (!read(line)) {
                bad++;
            }
        }
        boolean cut = all.length > 0 && all[all.length - 1] != '\n'; // only the line break is missing
        if (bad > 0) {
            File copy = new File(file.getPath() + ".broken");
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if (lines > LONG && lines > sums.size() * 4) {
            File old = new File(file.getParentFile(), "rubies-old/" + System.currentTimeMillis() + ".txt");
            Files.createDirectories(old.getParentFile().toPath());
            Files.copy(file.toPath(), old.toPath());
            StringBuilder b = new StringBuilder();
            sums.forEach((id, sum) -> b.append(System.currentTimeMillis()).append("\t-\tcarried over from ").append(old.getName()).append(account(id, 0, sum)).append(END).append('\n'));
            SafeFile.write(file, b.toString());
            cut = false;
        }
        out = new FileOutputStream(file, true);
        if (cut) {
            out.write('\n');
        }
    }

    private boolean read(String line) {
        String[] f = line.split("\t", -1);
        if (!line.endsWith(END) || f.length < 8 || (f.length - 4) % 4 != 0) {
            return false;
        }
        Map<UUID, Long> now = new HashMap<>();
        Map<UUID, String> who = new HashMap<>();
        try {
            for (int i = 3; i + 4 <= f.length - 1; i += 4) {
                UUID id = UUID.fromString(f[i]);
                long after = Long.parseLong(f[i + 3]);
                if (after < 0 || after > MOST) {
                    return false;
                }
                now.put(id, after);
                who.put(id, f[i + 1]);
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        sums.putAll(now);
        who.forEach((id, name) -> {
            if (!name.isEmpty()) {
                names.put(id, name);
            }
        });
        return true;
    }

    private static String clean(String text) {
        String t = text == null ? "" : text.replaceAll("[\\t\\r\\n]", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    private String account(UUID id, long change, long after) {
        return "\t" + id + "\t" + names.getOrDefault(id, "") + "\t" + change + "\t" + after;
    }

    /** The line is with the system when this returns, a killed server does not lose it. */
    private void write(String by, String reason, String accounts) throws IOException {
        if (out == null) {
            throw new IOException("closed");
        }
        long before = file.length();
        try {
            out.write((System.currentTimeMillis() + "\t" + clean(by) + "\t" + clean(reason) + accounts + END + "\n").getBytes(StandardCharsets.UTF_8));
            unsynced = true;
        } catch (IOException e) {
            out.getChannel().truncate(before); // a full disk: half a line must not stay
            throw e;
        }
    }

    public synchronized long get(UUID id) {
        return sums.getOrDefault(id, 0L);
    }

    /** The last name he was seen with here, or null. */
    public synchronized String name(UUID id) {
        return names.get(id);
    }

    /** A copy. */
    public synchronized Map<UUID, Long> all() {
        return new HashMap<>(sums);
    }

    /**
     * @param change more or less than nothing
     * @return what he has now, or -1 when he has not enough or would have too much; then nothing has changed
     */
    public synchronized long add(UUID id, String name, long change, String by, String reason) throws IOException {
        long now = get(id);
        if (change > MOST || change < -MOST || now + change < 0 || now + change > MOST) {
            return -1;
        }
        return change == 0 ? now : put(id, name, change, now + change, by, reason);
    }

    public synchronized long set(UUID id, String name, long sum, String by, String reason) throws IOException {
        if (sum < 0 || sum > MOST) {
            return -1;
        }
        return put(id, name, sum - get(id), sum, by, reason);
    }

    private long put(UUID id, String name, long change, long after, String by, String reason) throws IOException {
        known(id, name);
        write(by, reason, account(id, change, after));
        sums.put(id, after);
        return after;
    }

    private void known(UUID id, String name) {
        if (name != null && !clean(name).isEmpty()) {
            names.put(id, clean(name));
        }
    }

    /** Both sides at once. @return false when he has not enough or the other one would have too much */
    public synchronized boolean pay(UUID from, String fromName, UUID to, String toName, long sum) throws IOException {
        if (sum <= 0 || from.equals(to) || get(from) < sum || get(to) + sum > MOST) {
            return false;
        }
        known(from, fromName);
        known(to, toName);
        long left = get(from) - sum;
        long got = get(to) + sum;
        write(names.getOrDefault(from, from.toString()), "pay", account(from, -sum, left) + account(to, sum, got));
        sums.put(from, left);
        sums.put(to, got);
        return true;
    }

    /** Everything of the old UUID belongs to the new one, on the disk when this returns. A second time nothing changes. */
    public synchronized void move(UUID from, UUID to) throws IOException {
        long sum = get(from);
        if (!from.equals(to) && sum > 0) {
            if (get(to) + sum > MOST) {
                throw new IOException("too much for one account");
            }
            known(to, names.get(from));
            write("-", "another UUID", account(from, -sum, 0) + account(to, sum, get(to) + sum));
            sums.put(to, get(to) + sum);
            sums.put(from, 0L);
        }
        sync();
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
