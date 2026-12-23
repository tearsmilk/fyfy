package me.tearsmilk.meteorfy.economy;

import me.tearsmilk.meteorfy.util.SafeFile;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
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
    /** Entries that could not be read. They are written back as they were, their money does not move until an admin corrects or sets it. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    private double startBalance;
    private boolean dirty;
    /** The file could not be read: nothing is paid and nothing is written over it. */
    private boolean broken;

    public BuiltInEconomy(File folder, Logger logger) {
        this.file = new File(folder, "balances.yml");
        this.logger = logger;
        load();
    }

    private void load() {
        try {
            ConfigurationSection saved = read();
            broken = false;
            take(saved);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            logger.severe("balances.yml has an error, the built-in economy is off until you correct the file and use /meteor reload: " + e.getMessage());
            return;
        }
        if (!unread.isEmpty()) {
            File copy = new File(file.getParentFile(), "balances-broken.yml");
            try {
                Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                logger.warning("Could not copy balances.yml: " + e.getMessage());
            }
            unread.forEach((id, value) -> logger.severe("balances.yml: cannot read \"" + id + ": " + value + "\". The entry is left as it is and this account"
                    + " is closed until you correct it and use /meteor reload, or use /meteor eco set. A copy of the file: " + copy.getName()));
        }
    }

    private ConfigurationSection read() throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        if (file.exists()) {
            yaml.load(file);
            if (yaml.get("balances") != null && !yaml.isConfigurationSection("balances")) {
                throw new InvalidConfigurationException("\"balances\" is not a list of players");
            }
        }
        return yaml.getConfigurationSection("balances");
    }

    /** Takes what is not known yet: the balances in memory are newer than the file. */
    private void take(ConfigurationSection saved) {
        unread.clear();
        if (saved == null) {
            return;
        }
        for (String key : saved.getKeys(false)) {
            Object value = saved.get(key);
            try {
                double sum = value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
                if (Double.isNaN(sum) || Double.isInfinite(sum)) {
                    throw new IllegalArgumentException("is not a number");
                }
                balances.putIfAbsent(UUID.fromString(key), sum);
            } catch (IllegalArgumentException e) {
                unread.put(key, value);
            }
        }
    }

    /** For the reload command: the admin may have corrected the file. */
    public synchronized void reload() {
        if (broken) {
            load();
            if (!broken) {
                logger.info("balances.yml is read, the built-in economy works again.");
            }
        } else {
            takeCorrections();
            unread.forEach((id, value) -> logger.severe("balances.yml: still cannot read \"" + id + ": " + value + "\", this account stays closed."));
        }
    }

    private void takeCorrections() {
        if (unread.isEmpty()) {
            return;
        }
        Map<String, Object> before = new LinkedHashMap<>(unread);
        try {
            take(read());
        } catch (IOException | InvalidConfigurationException e) {
            unread.putAll(before);
            logger.severe("balances.yml has an error: " + e.getMessage());
        }
        // an account the admin has set by command since then
        balances.keySet().forEach(id -> unread.remove(id.toString()));
    }

    /** The balance is unknown: nothing may be added to it or taken from it. */
    public synchronized boolean closed(OfflinePlayer player) {
        return broken || unread.containsKey(player.getUniqueId().toString());
    }

    public synchronized void startBalance(double value) {
        this.startBalance = Math.max(0D, value);
    }

    @Override
    public String id() {
        return "builtin";
    }

    @Override
    public synchronized boolean available() {
        return !broken;
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return closed(player) ? 0D : balances.getOrDefault(player.getUniqueId(), startBalance);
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

    public synchronized boolean set(OfflinePlayer player, double amount) {
        if (broken || Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        unread.remove(player.getUniqueId().toString());
        balances.put(player.getUniqueId(), Math.round(amount * 100D) / 100D);
        dirty = true;
        return true;
    }

    /** On the disk when this returns; a crash cannot leave half a file. */
    public synchronized void save() {
        if (!dirty || broken) {
            return;
        }
        takeCorrections(); // the admin may be correcting the file right now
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
