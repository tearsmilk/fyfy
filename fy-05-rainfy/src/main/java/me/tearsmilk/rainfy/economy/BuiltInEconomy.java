package me.tearsmilk.rainfy.economy;

import me.tearsmilk.rainfy.util.YamlFiles;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** The plugin's own money, stored in balances.yml. */
public final class BuiltInEconomy implements Economy {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    private double startBalance;
    private boolean dirty;

    public BuiltInEconomy(File folder, Logger logger) {
        this.file = new File(folder, "balances.yml");
        this.logger = logger;
        ConfigurationSection saved = YamlFiles.load(file, logger).getConfigurationSection("balances");
        if (saved != null) {
            for (String key : saved.getKeys(false)) {
                try {
                    balances.put(UUID.fromString(key), saved.getDouble(key));
                } catch (IllegalArgumentException e) {
                    logger.warning("balances.yml: skipped a bad id " + key);
                }
            }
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
        return true;
    }

    @Override
    public synchronized double balance(OfflinePlayer player) {
        return balances.getOrDefault(player.getUniqueId(), startBalance);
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
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        balances.put(player.getUniqueId(), Math.round(amount * 100D) / 100D);
        dirty = true;
        return true;
    }

    /** Written to a temporary file first, so a crash cannot leave half a file. */
    public synchronized void save() {
        if (!dirty) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Double> e : balances.entrySet()) {
            yaml.set("balances." + e.getKey(), e.getValue());
        }
        File tmp = new File(file.getParentFile(), "balances.yml.tmp");
        try {
            yaml.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            logger.warning("Could not save balances.yml: " + e.getMessage());
        }
    }
}
