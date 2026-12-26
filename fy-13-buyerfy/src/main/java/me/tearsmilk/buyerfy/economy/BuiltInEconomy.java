package me.tearsmilk.buyerfy.economy;

import me.tearsmilk.buyerfy.util.SafeFile;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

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
import java.util.function.Consumer;
import java.util.logging.Logger;

/** The plugin's own money, stored in balances.yml. */
public final class BuiltInEconomy implements Economy {

    private final File file;
    private final Logger logger;
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Entries that could not be read. They are written back as they were, their money does not move until an admin corrects or sets it. */
    private final Map<String, Object> unread = new LinkedHashMap<>();
    /** Their money went to another id and the file does not know it yet: what it says about them is old. */
    private final Set<UUID> moved = new HashSet<>();
    /** Told of every change before it counts: uuid, balance, and so on; "-" = the account is gone. */
    private Consumer<String[]> log = line -> { };
    private double startBalance;
    private boolean dirty;
    /** The file as it was read or written last. */
    private byte[] known;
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
            logger.severe("balances.yml has an error, the built-in economy is off until you correct the file and use /buyerfy reload: " + e.getMessage());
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
                    + " is closed until you correct it and use /buyerfy reload, or use /buyerfy eco set. A copy of the file: " + copy.getName()));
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
                + ". To change a balance use /buyerfy eco set.");
    }

    private static Map<String, Object> values(byte[] content) throws InvalidConfigurationException {
        ConfigurationSection all = content == null ? null : parse(content);
        return all == null ? new LinkedHashMap<>() : new LinkedHashMap<>(all.getValues(false));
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
                UUID id = UUID.fromString(key);
                if (!moved.contains(id)) {
                    balances.putIfAbsent(id, sum);
                }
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
            try {
                keepEdit();
            } catch (IOException e) {
                logger.severe("Could not read balances.yml: " + e);
            }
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

    public synchronized boolean set(OfflinePlayer player, double amount) {
        if (broken || Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return false;
        }
        double sum = Math.round(amount * 100D) / 100D;
        log.accept(new String[] {player.getUniqueId().toString(), String.valueOf(sum)});
        unread.remove(player.getUniqueId().toString());
        balances.put(player.getUniqueId(), sum);
        dirty = true;
        return true;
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
        Double had = balances.get(to);
        double all = Math.round((sum + (had == null ? 0D : had)) * 100D) / 100D;
        log.accept(new String[] {from.toString(), "-", to.toString(), String.valueOf(all)});
        balances.remove(from);
        moved.add(from);
        balances.put(to, all);
        if (had != null) {
            logger.info("balances.yml: " + from + " had " + sum + " and " + to + " had " + had + ", now they are added up.");
        }
        dirty = true;
        save();
        return true;
    }

    public synchronized void log(Consumer<String[]> log) {
        this.log = log;
    }

    /** The log did not take a change: the file is written with the next save in any case. */
    public synchronized void saveSoon() {
        dirty = true;
    }

    /** A change from the log that the file may not know. The same line may come again. */
    public synchronized void restore(String[] line) {
        for (int i = 0; i + 1 < line.length; i += 2) {
            UUID id = UUID.fromString(line[i]);
            if (line[i + 1].equals("-")) {
                balances.remove(id);
                moved.add(id);
            } else {
                balances.put(id, Double.parseDouble(line[i + 1]));
                unread.remove(line[i]);
            }
        }
        dirty = true;
    }

    /** A crash cannot leave half a file. @return whether the file has every change now */
    public synchronized boolean save() {
        if (!dirty || broken) {
            return !dirty;
        }
        try {
            keepEdit();
        } catch (IOException e) {
            logger.severe("Could not read balances.yml. It is not written over, the balances are saved later: " + e);
            return false;
        }
        takeCorrections(); // the admin may be correcting the file right now
        YamlConfiguration yaml = new YamlConfiguration();
        unread.forEach((id, value) -> yaml.set("balances." + id, value));
        for (Map.Entry<UUID, Double> e : balances.entrySet()) {
            yaml.set("balances." + e.getKey(), e.getValue());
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
        return !dirty;
    }
}
