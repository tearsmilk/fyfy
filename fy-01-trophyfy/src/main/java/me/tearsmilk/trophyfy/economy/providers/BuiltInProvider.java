package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.economy.EconomyProvider;
import me.tearsmilk.trophyfy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/** Self-contained money economy persisted to balances.yml. Always available. */
public final class BuiltInProvider implements EconomyProvider {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Entries that could not be read. They are written back as they were until an admin corrects them. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    /** Earned while the old balance could not be read; added to it once it is known. */
    private final Map<UUID, Double> waiting = new HashMap<>();
    /** Their money went to another id and the file does not know it yet: what it says about them is old. */
    private final Set<UUID> moved = new HashSet<>();
    private boolean dirty;
    /** The file as it was read or written last. */
    private byte[] known;
    /** The file could not be read: nothing is written over it. */
    private boolean broken;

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
        deposit(player.getUniqueId(), amount);
    }

    synchronized void deposit(UUID id, double amount) {
        if (amount <= 0D) {
            return;
        }
        (closed(id) ? waiting : balances).merge(id, amount, Double::sum);
        dirty = true;
    }

    /** The old balance is not known. */
    private boolean closed(UUID id) {
        return broken || unread.containsKey(id.toString());
    }

    @Override
    public boolean supportsBalance() {
        return true;
    }

    @Override
    public double balance(Player player) {
        return balance(player.getUniqueId());
    }

    public synchronized double balance(UUID uuid) {
        return (closed(uuid) ? waiting : balances).getOrDefault(uuid, 0D);
    }

    private void load() {
        try {
            ConfigurationSection saved = read();
            broken = false;
            take(saved);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            logger.severe("balances.yml has an error, no balance is saved until you correct the file and use /trophy reload: " + e.getMessage());
            return;
        }
        if (!unread.isEmpty()) {
            File copy = new File(file.getParentFile(), "balances-broken.yml");
            try {
                Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                logger.warning("Could not copy balances.yml: " + e.getMessage());
            }
            unread.forEach((id, value) -> logger.severe("balances.yml: cannot read \"" + id + ": " + value + "\". The entry is left as it is"
                    + " until you correct it and use /trophy reload. A copy of the file: " + copy.getName()));
        }
    }

    private ConfigurationSection read() throws IOException, InvalidConfigurationException {
        byte[] now = SafeFile.read(file);
        ConfigurationSection saved = parse(now);
        known = now;
        return saved;
    }

    private static ConfigurationSection parse(byte[] content) throws InvalidConfigurationException {
        YamlConfiguration yaml = SafeFile.parse(content);
        if (yaml.get("balances") != null && !yaml.isConfigurationSection("balances")) {
            throw new InvalidConfigurationException("\"balances\" is not a list of players");
        }
        return yaml.getConfigurationSection("balances");
    }

    /**
     * The balances in memory are newer than the file. When somebody has edited it by hand, his version is kept beside it and he is told.
     * Corrected entries that were unreadable before are taken and need no copy.
     */
    private void keepEdit() throws IOException {
        byte[] now = SafeFile.read(file);
        if (now == null || Arrays.equals(now, known)) {
            return;
        }
        String what;
        try {
            Map<String, Object> is = values(now);
            Map<String, Object> changed = values(known);
            is.forEach((id, value) -> {
                if (value.equals(changed.get(id))) {
                    changed.remove(id);
                } else {
                    changed.put(id, value);
                }
            });
            changed.keySet().removeAll(unread.keySet());
            if (changed.isEmpty()) {
                return;
            }
            what = "was edited by hand while the server runs (" + changed.size() + " entries)";
        } catch (InvalidConfigurationException e) {
            what = "was edited by hand and has an error: " + e.getMessage();
        }
        File copy = SafeFile.copy(file, now, "edited");
        known = now;
        dirty = true;
        logger.warning("balances.yml " + what + ". The balances of the running server are newer and replace the edit, a copy of it is " + copy.getName()
                + ". To change a balance stop the server first.");
    }

    private static Map<String, Object> values(byte[] content) throws InvalidConfigurationException {
        ConfigurationSection all = content == null ? null : parse(content);
        return all == null ? new LinkedHashMap<>() : new LinkedHashMap<>(all.getValues(false));
    }

    /** Takes what is not known yet: the balances in memory are newer than the file. */
    private void take(ConfigurationSection saved) {
        unread.clear();
        if (saved != null) {
            for (String key : saved.getKeys(false)) {
                Object value = saved.get(key);
                try {
                    double sum = value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
                    if (Double.isNaN(sum) || Double.isInfinite(sum)) {
                        throw new IllegalArgumentException("is not a number");
                    }
                    UUID id = UUID.fromString(key);
                    if (!moved.contains(id)) {
                        balances.putIfAbsent(id, sum);
                    }
                } catch (IllegalArgumentException e) {
                    unread.put(key, value);
                }
            }
        }
        waiting.entrySet().removeIf(e -> {
            if (closed(e.getKey())) {
                return false;
            }
            balances.merge(e.getKey(), e.getValue(), Double::sum);
            dirty = true;
            return true;
        });
    }

    /** For the reload command: the admin may have corrected the file. */
    public synchronized void reload() {
        if (broken) {
            load();
            if (!broken) {
                logger.info("balances.yml is read, balances are saved again.");
            }
        } else {
            try {
                keepEdit();
            } catch (IOException e) {
                logger.severe("Could not read balances.yml: " + e);
            }
            takeCorrections();
            unread.forEach((id, value) -> logger.severe("balances.yml: still cannot read \"" + id + ": " + value + "\"."));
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
    }

    /**
     * The player has a new id. The sums are added up; both are in one file, so there is no moment with the money twice.
     * What cannot be read stays under the old id until it is corrected.
     */
    public synchronized boolean move(UUID from, UUID to) {
        Double sum = broken || unread.containsKey(from.toString()) ? null : balances.get(from);
        if (sum == null) {
            return false;
        }
        if (unread.containsKey(to.toString())) {
            logger.warning("balances.yml: the money of " + from + " cannot move to " + to + ", the entry there cannot be read. Correct it, the next join tries again.");
            return false;
        }
        balances.remove(from);
        moved.add(from);
        Double had = balances.get(to);
        balances.put(to, Math.round((sum + (had == null ? 0D : had)) * 100D) / 100D);
        if (had != null) {
            logger.info("balances.yml: " + from + " had " + sum + " and " + to + " had " + had + ", now they are added up.");
        }
        dirty = true;
        save();
        return true;
    }

    /** Money is written soon after it changed, so a crash costs players seconds and not minutes. */
    public synchronized void save() {
        if (!dirty || broken) {
            return;
        }
        try {
            keepEdit();
        } catch (IOException e) {
            logger.severe("Could not read balances.yml. It is not written over, the balances are saved later: " + e);
            return;
        }
        takeCorrections(); // the admin may be correcting the file right now
        YamlConfiguration yaml = new YamlConfiguration();
        unread.forEach((id, value) -> yaml.set("balances." + id, value));
        for (Map.Entry<UUID, Double> entry : balances.entrySet()) {
            yaml.set("balances." + entry.getKey(), entry.getValue());
        }
        try {
            String text = yaml.saveToString();
            SafeFile.write(file, text);
            known = text.getBytes(StandardCharsets.UTF_8);
            moved.clear();
            dirty = false;
        } catch (IOException e) {
            logger.warning("Could not save balances.yml: " + e.getMessage());
        }
    }
}
