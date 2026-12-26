package me.tearsmilk.startyfy.economy;

import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** The plugin's own money, stored in balances.yml. */
public final class BuiltInEconomy implements Economy {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Entries that could not be read. They are written back as they were, their money does not move until an admin sets it. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    private double startBalance;
    private boolean dirty;
    /** The file could not be read: nothing is paid and nothing is written over it. */
    private volatile boolean broken;

    public BuiltInEconomy(File folder, Logger logger) {
        this.file = new File(folder, "balances.yml");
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
        broken = bad;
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
    private boolean closed(OfflinePlayer player) {
        return unread.containsKey(player.getUniqueId().toString());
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
        return closed(player) ? 0 : balances.getOrDefault(player.getUniqueId(), startBalance);
    }

    @Override
    public synchronized boolean withdraw(OfflinePlayer player, double amount) {
        double now = balance(player);
        return !closed(player) && amount >= 0 && now >= amount && set(player, now - amount);
    }

    @Override
    public synchronized boolean deposit(OfflinePlayer player, double amount) {
        return !closed(player) && amount >= 0 && set(player, balance(player) + amount);
    }

    /** What everybody has. @param others who has not moved any money yet has what a new one gets */
    public synchronized Map<UUID, Double> all(java.util.Collection<UUID> others) {
        Map<UUID, Double> out = new HashMap<>(balances);
        others.forEach(id -> out.putIfAbsent(id, startBalance));
        out.keySet().removeIf(id -> unread.containsKey(id.toString()));
        return out;
    }

    public synchronized boolean set(OfflinePlayer player, double amount) {
        if (broken || Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        unread.remove(player.getUniqueId().toString());
        balances.put(player.getUniqueId(), Math.round(amount * 100D) / 100D);
        dirty = true;
        return true;
    }

    /** The account goes to the new UUID of its owner. On the disk when this returns. */
    public synchronized void move(UUID from, UUID to) throws IOException {
        if (broken) {
            throw new IOException("balances.yml has an error");
        }
        Object odd = unread.remove(from.toString());
        Double sum = balances.remove(from);
        if (odd != null || sum != null) {
            if (odd != null) {
                unread.put(to.toString(), odd);
                balances.remove(to);
            } else if (!unread.containsKey(to.toString())) {
                balances.merge(to, sum, Double::sum); // both are his
            } else {
                balances.put(from, sum);
                throw new IOException("the account " + to + " in balances.yml cannot be read, correct it");
            }
            dirty = true;
        }
        save(); // also when an earlier try has only changed the memory
        if (dirty) {
            throw new IOException("balances.yml could not be written");
        }
    }

    /** On the disk when this returns; a crash cannot leave half a file. */
    public synchronized void save() {
        if (!dirty) {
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
        }
    }
}
