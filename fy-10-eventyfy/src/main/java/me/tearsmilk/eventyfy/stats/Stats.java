package me.tearsmilk.eventyfy.stats;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Counters of the players and their tops, in stats.yml. All methods from any thread. */
public final class Stats implements Module {

    public enum Stat {
        /** Pieces of loot picked up (called by vol-loot). */
        LOOT,
        /** Hearts won (vol-loot). */
        HEARTS,
        /** Presents opened under the tree (vol-loot). */
        PRESENTS,
        /** Big presents won (vol-loot). */
        BIG,
        /** Money from volcanoes (vol-loot). */
        MONEY,
        /** Volcanoes where at least one piece was picked up or the heart won (vol-lead). */
        VOLCANOES,
        /** First places by loot (vol-lead). */
        WINS,
        /** Players killed in the zone (vol-ui). */
        KILLS;

        /** For texts, commands and files: "loot". */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Null when there is no such counter. */
        public static Stat of(String key) {
            for (Stat s : values()) {
                if (s.name().equalsIgnoreCase(key)) {
                    return s;
                }
            }
            return null;
        }
    }

    /** One line of a top. Immutable. */
    public static final class Row {
        public final UUID player;
        public final String name;
        public final double value;

        Row(UUID player, String name, double value) {
            this.player = player;
            this.name = name;
            this.value = value;
        }
    }

    private static final class Counters {
        String name;
        final Map<Stat, Double> values = new EnumMap<>(Stat.class);
    }

    private static final long SAVE_EVERY_TICKS = 20 * 30;

    private final EventyFyPlugin plugin;
    private final File file;
    private final Map<UUID, Counters> players = new HashMap<>();
    private final Map<Stat, List<Row>> tops = new EnumMap<>(Stat.class);
    private boolean dirty;

    public Stats(EventyFyPlugin plugin) {
        this(plugin, new File(plugin.getDataFolder(), "stats.yml"));
    }

    Stats(EventyFyPlugin plugin, File file) {
        this.plugin = plugin;
        this.file = file;
    }

    @Override
    public void enable() {
        read();
        plugin.sched().globalTimer(this::saveSoon, SAVE_EVERY_TICKS);
    }

    synchronized void read() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            File copy = new File(file.getParentFile(), "stats-broken-" + System.currentTimeMillis() + ".yml");
            plugin.getLogger().severe("stats.yml cannot be read, it is kept as " + copy.getName()
                    + (file.renameTo(copy) ? "" : " (renaming failed)") + " and the counting starts anew: " + e.getMessage());
            return;
        }
        ConfigurationSection all = y.getConfigurationSection("players");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            try {
                Counters c = new Counters();
                c.name = String.valueOf(all.getString(id + ".name"));
                for (Stat s : Stat.values()) {
                    double v = all.getDouble(id + "." + s.key());
                    if (v > 0 && !Double.isInfinite(v)) {
                        c.values.put(s, v);
                    }
                }
                players.put(UUID.fromString(id), c);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("stats.yml: '" + id + "' is not an id of a player, skipped");
            }
        }
    }

    private synchronized String text() {
        YamlConfiguration y = new YamlConfiguration();
        players.forEach((id, c) -> {
            y.set("players." + id + ".name", c.name);
            c.values.forEach((s, v) -> y.set("players." + id + "." + s.key(), v == Math.rint(v) && v < 1e15 ? (Object) v.longValue() : v));
        });
        dirty = false;
        return y.saveToString();
    }

    private synchronized boolean dirty() {
        return dirty;
    }

    private void saveSoon() {
        if (dirty()) {
            plugin.io(this::write);
        }
    }

    private void write() {
        try {
            SafeFile.write(file, text());
        } catch (IOException e) {
            synchronized (this) {
                dirty = true;
            }
            plugin.trouble("Writing stats.yml", e);
        }
    }

    @Override
    public void disable() {
        if (dirty()) {
            write();
        }
    }

    public synchronized void add(UUID player, String name, Stat stat, double amount) {
        if (!(amount > 0) || Double.isInfinite(amount)) {
            return;
        }
        Counters c = players.computeIfAbsent(player, k -> new Counters());
        c.name = name;
        c.values.merge(stat, amount, (a, b) -> Math.round((a + b) * 100) / 100D);
        tops.remove(stat);
        dirty = true;
    }

    public synchronized double get(UUID player, Stat stat) {
        Counters c = players.get(player);
        return c == null ? 0 : c.values.getOrDefault(stat, 0D);
    }

    /** The best first; players without anything are left out. */
    public synchronized List<Row> top(Stat stat) {
        return tops.computeIfAbsent(stat, s -> {
            List<Row> out = new ArrayList<>();
            players.forEach((id, c) -> {
                double v = c.values.getOrDefault(s, 0D);
                if (v > 0) {
                    out.add(new Row(id, c.name, v));
                }
            });
            out.sort((a, b) -> a.value != b.value ? Double.compare(b.value, a.value) : a.name.compareTo(b.name));
            return Collections.unmodifiableList(out);
        });
    }

    /** From 1; 0 when the player has nothing. */
    public int place(UUID player, Stat stat) {
        int n = 0;
        for (Row r : top(stat)) {
            n++;
            if (r.player.equals(player)) {
                return n;
            }
        }
        return 0;
    }

    /** The player has a new id: what he has under both is added up. On the disk when this returns, so not on a thread of the server. */
    public boolean move(UUID from, UUID to) {
        synchronized (this) {
            Counters old = from.equals(to) ? null : players.remove(from);
            if (old == null) {
                return false;
            }
            Counters now = players.computeIfAbsent(to, k -> new Counters());
            now.name = now.name == null ? old.name : now.name;
            old.values.forEach((s, v) -> now.values.merge(s, v, (a, b) -> Math.round((a + b) * 100) / 100D));
            tops.clear();
            dirty = true;
        }
        write();
        return true;
    }

    /** Somebody who has a counter here, by name in any case; null when unknown. */
    public synchronized UUID find(String name) {
        for (Map.Entry<UUID, Counters> e : players.entrySet()) {
            if (name.equalsIgnoreCase(e.getValue().name)) {
                return e.getKey();
            }
        }
        return null;
    }
}
