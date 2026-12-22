package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.economy.EconomyProvider;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** Self-contained money economy persisted to balances.yml. Always available. */
public final class BuiltInProvider implements EconomyProvider {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new ConcurrentHashMap<>();

    public BuiltInProvider(File dataFolder, Logger logger) {
        this.file = new File(dataFolder, "balances.yml");
        this.logger = logger;
        load();
    }

    @Override
    public String id() {
        return "builtin";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void deposit(Player player, double amount) {
        if (amount <= 0D) {
            return;
        }
        balances.merge(player.getUniqueId(), amount, Double::sum);
    }

    public void withdraw(UUID uuid, double amount) {
        balances.merge(uuid, -amount, Double::sum);
        if (balances.get(uuid) != null && balances.get(uuid) < 0D) {
            balances.put(uuid, 0D);
        }
    }

    @Override
    public boolean supportsBalance() {
        return true;
    }

    @Override
    public double balance(Player player) {
        return balances.getOrDefault(player.getUniqueId(), 0D);
    }

    public double balance(UUID uuid) {
        return balances.getOrDefault(uuid, 0D);
    }

    public void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        if (yaml.getConfigurationSection("balances") == null) {
            return;
        }
        for (String key : yaml.getConfigurationSection("balances").getKeys(false)) {
            try {
                balances.put(UUID.fromString(key), yaml.getDouble("balances." + key));
            } catch (IllegalArgumentException ignored) {
                // malformed uuid, skip
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Double> entry : balances.entrySet()) {
            yaml.set("balances." + entry.getKey(), entry.getValue());
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            yaml.save(file);
        } catch (IOException e) {
            logger.warning("Could not save balances.yml: " + e.getMessage());
        }
    }

    public Map<UUID, Double> snapshot() {
        return new ConcurrentHashMap<>(balances);
    }
}
