package me.tearsmilk.relogfy.economy;

import me.tearsmilk.relogfy.util.YamlFiles;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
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

    public synchronized void save() {
        if (!dirty) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Double> e : balances.entrySet()) {
            yaml.set("balances." + e.getKey(), e.getValue());
        }
        if (YamlFiles.save(yaml, file, logger)) {
            dirty = false;
        }
    }
}
