package me.tearsmilk.startyfy.economy;

import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * The plugin's own money, stored in balances.yml and balances.log. Every change is first a line at the end of the log,
 * with what the accounts have after it; only when the line is with the system does the change count, so a killed server
 * loses nothing that was reported as done. A payment from one to another is one line, a crash leaves all of it or nothing.
 * At the start the log is read on top of balances.yml; when balances.yml has everything, the log is emptied.
 *
 * <pre>TIME	reason	UUID	after	[UUID	after ...]	.      after "-" = the account is gone (it moved)</pre>
 */
public final class BuiltInEconomy implements Economy {

    private static final String END = "\t.";

    private final File file;
    private final File journal;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Entries that could not be read. They are written back as they were, their money does not move until an admin sets it. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    private double startBalance;
    private boolean dirty;
    /** The file could not be read: nothing is paid and nothing is written over it. */
    private volatile boolean broken;
    private FileOutputStream out;
    private boolean unsynced;

    public BuiltInEconomy(File folder, Logger logger) {
        this.file = new File(folder, "balances.yml");
        this.journal = new File(folder, "balances.log");
        this.logger = logger;
        read();
    }

    /** After /starty reload: the owner may have corrected the file. */
    public synchronized void retry() {
        if (broken) {
            read();
        }
    }

    private void read() {
        YamlConfiguration yaml = new YamlConfiguration();
        boolean bad = false;
        try {
            if (file.exists()) {
                yaml.load(file);
                if (yaml.get("balances") != null && !yaml.isConfigurationSection("balances")) {
                    throw new InvalidConfigurationException("\"balances\" is not a list of players");
                }
            }
        } catch (IOException | InvalidConfigurationException e) {
            bad = true;
            logger.severe("balances.yml has an error, the built-in economy is off until the file is fixed, then /" + Brand.COMMAND + " reload: " + e.getMessage());
        }
        balances.clear();
        unread.clear();
        ConfigurationSection saved = yaml.getConfigurationSection("balances");
        if (saved != null) {
            for (String key : saved.getKeys(false)) {
                Object value = saved.get(key);
                try {
                    double sum = value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
                    if (Double.isNaN(sum) || Double.isInfinite(sum)) {
                        throw new IllegalArgumentException("is not a number");
                    }
                    balances.put(UUID.fromString(key), sum);
                } catch (IllegalArgumentException e) {
                    unread.put(key, value);
                }
            }
            if (!unread.isEmpty()) {
                keepCopy();
            }
        }
        if (!bad) {
            try {
                replay();
            } catch (IOException e) {
                bad = true;
                logger.severe("balances.log cannot be read, the built-in economy is off until it can, then /" + Brand.COMMAND + " reload: " + e.getMessage());
            }
        }
        broken = bad;
    }

    /** The changes balances.yml may not know yet; a line the server died in the middle of has not happened. */
    private void replay() throws IOException {
        close();
        byte[] all = journal.exists() ? Files.readAllBytes(journal.toPath()) : new byte[0];
        int whole = all.length;
        while (whole > 0 && all[whole - 1] != '\n') {
            whole--;
        }
        boolean torn = whole < all.length && !new String(all, whole, all.length - whole, StandardCharsets.UTF_8).endsWith(END);
        if (torn) {
            all = Arrays.copyOf(all, whole);
        }
        int lines = 0;
        int bad = 0;
        for (String line : new String(all, StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            lines++;
            if (!apply(line)) {
                bad++;
            }
        }
        if (bad > 0) {
            File copy = new File(journal.getPath() + ".broken");
            Files.copy(journal.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            logger.severe("balances.log: " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if (lines > 0) {
            dirty = true; // balances.yml gets them with the next save, then the log is emptied
        }
        out = new FileOutputStream(journal, true);
        if (torn) {
            out.getChannel().truncate(whole);
        } else if (all.length > 0 && all[all.length - 1] != '\n') {
            out.write('\n'); // a whole line, only its line break is missing
        }
    }

    /** One line of the log; false when it makes no sense. */
    static boolean parse(String line, Map<UUID, Double> into) {
        String[] f = line.split("\t", -1);
        if (!line.endsWith(END) || f.length < 5 || (f.length - 3) % 2 != 0) {
            return false;
        }
        Map<UUID, Double> now = new HashMap<>();
        try {
            for (int i = 2; i + 1 < f.length - 1; i += 2) {
                UUID id = UUID.fromString(f[i]);
                double after = f[i + 1].equals("-") ? Double.NaN : Double.parseDouble(f[i + 1]);
                if (!f[i + 1].equals("-") && (Double.isNaN(after) || Double.isInfinite(after) || after < 0)) {
                    return false;
                }
                now.put(id, after);
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        into.putAll(now);
        return true;
    }

    private boolean apply(String line) {
        Map<UUID, Double> now = new HashMap<>();
        if (!parse(line, now)) {
            return false;
        }
        now.forEach((id, after) -> {
            unread.remove(id.toString());
            if (Double.isNaN(after)) {
                balances.remove(id);
            } else {
                balances.put(id, after);
            }
        });
        return true;
    }

    /** With the system when this returns: a killed server keeps it. A disk that is full keeps no half line. */
    private void write(String reason, Object... accounts) throws IOException {
        if (out == null) {
            throw new IOException("balances.log is not open");
        }
        StringBuilder b = new StringBuilder().append(System.currentTimeMillis()).append('\t').append(reason.replaceAll("[\\t\\r\\n]", " "));
        for (int i = 0; i + 1 < accounts.length; i += 2) {
            b.append('\t').append(accounts[i]).append('\t').append(accounts[i + 1] instanceof Double ? text((Double) accounts[i + 1]) : accounts[i + 1]);
        }
        long before = out.getChannel().size();
        try {
            out.write(b.append(END).append('\n').toString().getBytes(StandardCharsets.UTF_8));
            unsynced = true;
        } catch (IOException e) {
            try {
                out.getChannel().truncate(before);
            } catch (IOException ignored) {
                // the half line is cut at the next start
            }
            throw e;
        }
    }

    private static String text(double sum) {
        return sum == Math.rint(sum) && Math.abs(sum) < 1e15 ? String.valueOf((long) sum) : String.valueOf(sum);
    }

    private static double cents(double amount) {
        return Math.round(amount * 100D) / 100D;
    }

    private void keepCopy() {
        File copy = new File(file.getParentFile(), "balances-broken.yml");
        try {
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            logger.warning("Could not copy balances.yml: " + e.getMessage());
        }
        unread.forEach((id, value) -> logger.severe("balances.yml: cannot read \"" + id + ": " + value + "\". The entry is left as it is and this account is closed"
                + " until you correct it and restart, or use /eco set. A copy of the file: " + copy.getName()));
    }

    /** The balance is unknown: nothing may be added to it or taken from it. */
    private boolean closed(UUID id) {
        return unread.containsKey(id.toString());
    }

    public synchronized void startBalance(double value) {
        this.startBalance = Math.max(0D, value);
    }

    @Override
    public String id() {
        return "builtin";
    }

    @Override
    public boolean available() {
        return !broken;
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return balance(player.getUniqueId());
    }

    public synchronized double balance(UUID id) {
        return closed(id) ? 0 : balances.getOrDefault(id, startBalance);
    }

    @Override
    public synchronized boolean withdraw(OfflinePlayer player, double amount) {
        return amount >= 0 && add(player.getUniqueId(), -amount, "take");
    }

    @Override
    public synchronized boolean deposit(OfflinePlayer player, double amount) {
        return amount >= 0 && add(player.getUniqueId(), amount, "give");
    }

    /** @param change below 0 takes; false when he has not enough, or it could not be written down */
    public synchronized boolean add(UUID id, double change, String reason) {
        double now = balance(id);
        return !closed(id) && !Double.isNaN(change) && !Double.isInfinite(change) && now + change >= 0 && put(id, now + change, reason);
    }

    /** What everybody has. @param others who has not moved any money yet has what a new one gets */
    public synchronized Map<UUID, Double> all(java.util.Collection<UUID> others) {
        Map<UUID, Double> out = new HashMap<>(balances);
        others.forEach(id -> out.putIfAbsent(id, startBalance));
        out.keySet().removeIf(id -> unread.containsKey(id.toString()));
        return out;
    }

    public synchronized boolean set(OfflinePlayer player, double amount) {
        return set(player.getUniqueId(), amount);
    }

    public synchronized boolean set(UUID id, double amount) {
        return put(id, amount, "set");
    }

    private boolean put(UUID id, double amount, String reason) {
        if (broken || Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        double sum = cents(amount);
        try {
            write(reason, id, sum);
        } catch (IOException e) {
            logger.warning("balances.log could not be written, the money of " + id + " stays as it was: " + e.getMessage());
            return false;
        }
        unread.remove(id.toString());
        balances.put(id, sum);
        dirty = true;
        return true;
    }

    /** From one to the other in one step: a crash leaves both sides or none. False when he has not enough or it could not be written down. */
    public synchronized boolean transfer(UUID from, UUID to, double amount) {
        if (broken || from.equals(to) || closed(from) || closed(to) || Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0) {
            return false;
        }
        double left = cents(balance(from) - amount);
        double got = cents(balance(to) + amount);
        if (left < 0) {
            return false;
        }
        try {
            write("pay", from, left, to, got);
        } catch (IOException e) {
            logger.warning("balances.log could not be written, the payment of " + amount + " from " + from + " did not happen: " + e.getMessage());
            return false;
        }
        balances.put(from, left);
        balances.put(to, got);
        dirty = true;
        return true;
    }

    /** The account goes to the new UUID of its owner. On the disk when this returns. */
    public synchronized void move(UUID from, UUID to) throws IOException {
        if (broken) {
            throw new IOException("balances.yml has an error");
        }
        Object odd = unread.remove(from.toString());
        Double sum = balances.get(from);
        if (odd != null) { // not a number: it goes as it is, through the file
            unread.put(to.toString(), odd);
            balances.remove(to);
            balances.remove(from);
            dirty = true;
            save();
            if (dirty) {
                throw new IOException("balances.yml could not be written");
            }
            return;
        }
        if (sum != null) {
            if (unread.containsKey(to.toString())) {
                throw new IOException("the account " + to + " in balances.yml cannot be read, correct it");
            }
            Double had = balances.get(to);
            double all = cents(sum + (had == null ? 0 : had)); // both are his
            write("another UUID", from, "-", to, all);
            balances.remove(from);
            balances.put(to, all);
            dirty = true;
        }
        sync();
        save(); // balances.yml too, for whoever reads it; the log has it already when this cannot be written
    }

    /** So that also a power cut loses nothing of what was written before. Any thread, cheap when nothing is new. */
    public synchronized void sync() {
        if (unsynced && out != null) {
            try {
                out.getFD().sync();
                unsynced = false;
            } catch (IOException e) {
                logger.warning("balances.log could not be synced: " + e.getMessage());
            }
        }
    }

    /** balances.yml gets everything, then the log is emptied. A crash cannot leave half a file. */
    public synchronized void save() {
        if (!dirty || broken) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        unread.forEach((id, value) -> yaml.set("balances." + id, value));
        for (Map.Entry<UUID, Double> e : balances.entrySet()) {
            yaml.set("balances." + e.getKey(), e.getValue());
        }
        try {
            SafeFile.write(file, yaml.saveToString());
            dirty = false;
        } catch (IOException e) {
            logger.warning("Could not save balances.yml: " + e.getMessage());
            return;
        }
        try {
            if (out != null) {
                out.getChannel().truncate(0); // everything in it is in balances.yml now, and nothing can come in between: we hold the lock
                unsynced = false;
            }
        } catch (IOException e) {
            logger.warning("balances.log could not be emptied, it is read again at the next start (that does no harm): " + e.getMessage());
        }
    }

    /** At the stop, after the last save. */
    public synchronized void close() {
        if (out != null) {
            sync();
            try {
                out.close();
            } catch (IOException ignored) {
                // nothing is lost: every line is with the system already
            }
            out = null;
        }
    }
}
