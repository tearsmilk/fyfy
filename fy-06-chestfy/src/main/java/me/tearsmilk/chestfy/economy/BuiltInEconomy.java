package me.tearsmilk.chestfy.economy;

import me.tearsmilk.chestfy.util.Disk;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * The plugin's own money, stored in balances.yml. Money and slots are two files, so a purchase is noted
 * next to the balance it was taken from until the slots are on the disk. balances.yml is always written
 * before a storage; when the server dies in between, {@link #settle} gives the money back.
 */
public final class BuiltInEconomy implements Economy {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Purchases whose slots may not be on the disk yet: owner, number, price. */
    private final Map<UUID, TreeMap<Long, Double>> open = new HashMap<>();
    /** Entries whose id is not one of a player. They are written back as they were. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    private long lastPayment;
    private double startBalance;
    private boolean dirty;
    /** False when balances.yml is damaged: nothing is paid or written then, so nothing gets lost. */
    private final boolean readable;
    private final Object writing = new Object();
    /** The file as it was read or written last. Guarded by writing. */
    private byte[] known;

    public BuiltInEconomy(File folder, Logger logger) {
        this.file = new File(folder, "balances.yml");
        this.logger = logger;
        YamlConfiguration yaml = new YamlConfiguration();
        boolean ok = true;
        try {
            known = Disk.read(file);
            yaml = Disk.parse(known);
            check(section(yaml, "balances"));
            readOpen(section(yaml, "open"));
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            ok = false;
            logger.severe("balances.yml cannot be read: " + e.getMessage() + ". The file is not touched and the"
                    + " built-in money is switched off until it is repaired and the server restarted");
        }
        readable = ok;
        ConfigurationSection saved = yaml.getConfigurationSection("balances");
        if (saved != null) {
            for (String key : saved.getKeys(false)) {
                try {
                    balances.put(UUID.fromString(key), saved.getDouble(key));
                } catch (IllegalArgumentException e) {
                    unread.put(key, saved.get(key));
                    logger.warning("balances.yml: \"" + key + ": " + saved.get(key) + "\" is not the id of a player. The entry stays in the file as it is."
                            + " Stop the server to correct it");
                }
            }
        }
    }

    private static ConfigurationSection section(YamlConfiguration yaml, String key) throws InvalidConfigurationException {
        if (yaml.get(key) != null && !yaml.isConfigurationSection(key)) {
            throw new InvalidConfigurationException("\"" + key + "\" is not a list of players");
        }
        return yaml.getConfigurationSection(key);
    }

    /** Edited by hand and "1000,5" is a text now: read as 0 and saved again, the money would be gone. */
    private static void check(ConfigurationSection saved) throws InvalidConfigurationException {
        for (String key : saved == null ? Collections.<String>emptySet() : saved.getKeys(false)) {
            if (!(saved.get(key) instanceof Number)) {
                throw new InvalidConfigurationException(key + ": " + saved.get(key) + " is not a number");
            }
        }
    }

    private void readOpen(ConfigurationSection saved) throws InvalidConfigurationException {
        for (String key : saved == null ? Collections.<String>emptySet() : saved.getKeys(false)) {
            ConfigurationSection payments = saved.getConfigurationSection(key);
            check(payments);
            TreeMap<Long, Double> all = new TreeMap<>();
            for (String number : payments == null ? Collections.<String>emptySet() : payments.getKeys(false)) {
                all.put(Long.parseLong(number), payments.getDouble(number));
            }
            open.put(UUID.fromString(key), all);
        }
    }

    // ---- purchases ---------------------------------------------------------------------

    /**
     * Take the money for slots.
     *
     * @param after the number of the last purchase that gave slots to this storage
     * @return the number of this one, to be written into the storage together with the slots; 0 when it was not paid
     */
    public synchronized long pay(OfflinePlayer player, double price, long after) {
        if (!withdraw(player, price)) {
            return 0L;
        }
        lastPayment = Math.max(System.currentTimeMillis(), Math.max(lastPayment, after) + 1L);
        open.computeIfAbsent(player.getUniqueId(), id -> new TreeMap<>()).put(lastPayment, price);
        return lastPayment;
    }

    /** The slots of this purchase are on the disk, or, with refund, there are none and the money goes back. */
    public synchronized void close(UUID player, long number, boolean refund) {
        TreeMap<Long, Double> payments = open.get(player);
        Double price = payments == null ? null : payments.remove(number);
        if (price != null) {
            if (payments.isEmpty()) {
                open.remove(player);
            }
            dirty = true;
            if (refund) {
                set(player, balance(player) + price);
            }
        }
    }

    /**
     * After a crash: which open purchases have their slots in this storage? The others are paid back.
     * Only for a storage that comes from the disk, nobody can be paying into it then.
     */
    public synchronized void settle(UUID owner, long storedPayment) {
        TreeMap<Long, Double> payments = open.get(owner);
        for (long number : payments == null ? Collections.<Long>emptyList() : new ArrayList<>(payments.keySet())) {
            boolean refund = number > storedPayment;
            if (refund) {
                logger.info("The server stopped before " + owner + " got the slots paid for, "
                        + payments.get(number) + " are given back");
            }
            close(owner, number, refund);
        }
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
        return readable;
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return balance(player.getUniqueId());
    }

    private double balance(UUID player) {
        return balances.getOrDefault(player, startBalance);
    }

    @Override
    public synchronized boolean withdraw(OfflinePlayer player, double amount) {
        double now = balance(player);
        return amount >= 0 && now >= amount && set(player, now - amount);
    }

    @Override
    public synchronized boolean deposit(OfflinePlayer player, double amount) {
        return amount >= 0 && set(player, balance(player) + amount);
    }

    public synchronized boolean set(OfflinePlayer player, double amount) {
        return set(player.getUniqueId(), amount);
    }

    private boolean set(UUID player, double amount) {
        if (!readable || Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        balances.put(player, Math.round(amount * 100D) / 100D);
        dirty = true;
        return true;
    }

    /** The player has a new id. The sums are added up; both are in one file, so there is no moment with the money twice. */
    public boolean move(UUID from, UUID to) {
        synchronized (this) {
            Double sum = readable ? balances.remove(from) : null;
            if (sum == null) {
                return false;
            }
            Double had = balances.get(to);
            set(to, sum + (had == null ? 0D : had));
            if (had != null) {
                logger.info("balances.yml: " + from + " had " + sum + " and " + to + " had " + had + ", now they are added up.");
            }
        }
        save();
        return true;
    }

    /** For the reload command: tell the admin at once when his edit of the file is not used. */
    public void reload() {
        synchronized (writing) {
            try {
                if (readable && keepEdit()) {
                    synchronized (this) {
                        dirty = true;
                    }
                }
            } catch (IOException e) {
                logger.severe("Could not read balances.yml: " + e);
            }
        }
        save();
    }

    /**
     * The balances in memory are newer than the file. When somebody has edited it by hand, his version is kept beside it and he is told.
     *
     * @return whether the file has been edited
     */
    private boolean keepEdit() throws IOException {
        byte[] now = Disk.read(file);
        if (now == null || Arrays.equals(now, known)) {
            return false;
        }
        String what = "was edited by hand while the server runs";
        try {
            if (values(now).equals(values(known))) {
                return false; // only a comment or the order
            }
        } catch (InvalidConfigurationException e) {
            what = "was edited by hand and has an error: " + e.getMessage();
        }
        File copy = Disk.copy(file, now, "edited");
        known = now;
        logger.warning("balances.yml " + what + ". The balances of the running server are newer and replace the edit, a copy of it is " + copy.getName()
                + ". To change a balance use /cfy eco set");
        return true;
    }

    private static Map<String, Object> values(byte[] content) throws InvalidConfigurationException {
        Map<String, Object> all = Disk.parse(content).getValues(true);
        all.values().removeIf(v -> v instanceof ConfigurationSection);
        return all;
    }

    /** From any thread. */
    public void save() {
        synchronized (writing) { // the copy is made inside, so a later save never writes older numbers
            YamlConfiguration yaml = new YamlConfiguration();
            synchronized (this) {
                if (!dirty || !readable) {
                    return;
                }
            }
            try {
                keepEdit();
            } catch (IOException e) {
                logger.severe("Could not read balances.yml. It is not written over, the balances are saved later: " + e);
                return;
            }
            synchronized (this) {
                unread.forEach((id, value) -> yaml.set("balances." + id, value));
                for (Map.Entry<UUID, Double> e : balances.entrySet()) {
                    yaml.set("balances." + e.getKey(), e.getValue());
                }
                for (Map.Entry<UUID, TreeMap<Long, Double>> e : open.entrySet()) {
                    for (Map.Entry<Long, Double> payment : e.getValue().entrySet()) {
                        yaml.set("open." + e.getKey() + "." + payment.getKey(), payment.getValue());
                    }
                }
                dirty = false;
            }
            try {
                byte[] bytes = yaml.saveToString().getBytes(StandardCharsets.UTF_8);
                Disk.replace(file.toPath(), bytes);
                known = bytes;
            } catch (IOException e) {
                synchronized (this) {
                    dirty = true;
                }
                logger.warning("Could not save balances.yml: " + e.getMessage());
            }
        }
    }
}
