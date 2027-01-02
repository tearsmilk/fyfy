package me.tearsmilk.relogfy.stats;

import me.tearsmilk.relogfy.util.YamlFiles;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** Kills, deaths and combat logs, stored in stats.yml. */
public final class Stats {

    public enum Kind {
        KILLS, DEATHS, LOGS;

        public static Kind of(String name) {
            for (Kind k : values()) {
                if (k.name().equalsIgnoreCase(name)) {
                    return k;
                }
            }
            return null;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final class Row {
        public final String name;
        public final int value;

        Row(String name, int value) {
            this.name = name;
            this.value = value;
        }
    }

    private static final class Entry {
        String name = "?";
        final int[] values = new int[Kind.values().length];
        boolean pvp;
    }

    private final File file;
    private final Logger log;
    private final Map<UUID, Entry> all = new HashMap<>();
    private boolean dirty;

    public Stats(File folder, Logger log) {
        this.file = new File(folder, "stats.yml");
        this.log = log;
        ConfigurationSection saved = YamlFiles.load(file, log).getConfigurationSection("players");
        if (saved == null) {
            return;
        }
        for (String key : saved.getKeys(false)) {
            try {
                Entry e = new Entry();
                e.name = saved.getString(key + ".name", "?");
                for (Kind k : Kind.values()) {
                    e.values[k.ordinal()] = saved.getInt(key + "." + k.key());
                }
                e.pvp = saved.getBoolean(key + ".pvp-accepted");
                all.put(UUID.fromString(key), e);
            } catch (IllegalArgumentException ex) {
                log.warning("stats.yml: skipped a bad id " + key);
            }
        }
    }

    private synchronized void add(UUID id, String name, Kind kind) {
        Entry e = all.computeIfAbsent(id, k -> new Entry());
        if (name != null) {
            e.name = name;
        }
        e.values[kind.ordinal()]++;
        dirty = true;
    }

    public void addKill(UUID id, String name) {
        add(id, name, Kind.KILLS);
    }

    public void addDeath(UUID id, String name) {
        add(id, name, Kind.DEATHS);
    }

    public void addLog(UUID id, String name) {
        add(id, name, Kind.LOGS);
    }

    public synchronized int get(UUID id, Kind kind) {
        Entry e = all.get(id);
        return e == null ? 0 : e.values[kind.ordinal()];
    }

    /** Whether the player gave up his newbie protection. */
    public synchronized boolean pvpAccepted(UUID id) {
        Entry e = all.get(id);
        return e != null && e.pvp;
    }

    public synchronized void acceptPvp(UUID id, String name) {
        Entry e = all.computeIfAbsent(id, k -> new Entry());
        e.name = name;
        e.pvp = true;
        dirty = true;
    }

    public synchronized List<Row> top(Kind kind, int count) {
        List<Row> rows = new ArrayList<>();
        for (Entry e : all.values()) {
            if (e.values[kind.ordinal()] > 0) {
                rows.add(new Row(e.name, e.values[kind.ordinal()]));
            }
        }
        rows.sort((a, b) -> a.value != b.value ? Integer.compare(b.value, a.value) : a.name.compareToIgnoreCase(b.name));
        return rows.size() > count ? new ArrayList<>(rows.subList(0, count)) : rows;
    }

    /** The player has a new id: his numbers are added to what is there. */
    public synchronized boolean move(UUID from, UUID to) {
        Entry old = all.remove(from);
        if (old == null) {
            return false;
        }
        Entry e = all.computeIfAbsent(to, k -> new Entry());
        e.name = old.name;
        for (Kind k : Kind.values()) {
            e.values[k.ordinal()] += old.values[k.ordinal()];
        }
        e.pvp |= old.pvp;
        dirty = true;
        save();
        return true;
    }

    public synchronized void save() {
        if (!dirty) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Entry> e : all.entrySet()) {
            String path = "players." + e.getKey();
            yaml.set(path + ".name", e.getValue().name);
            for (Kind k : Kind.values()) {
                yaml.set(path + "." + k.key(), e.getValue().values[k.ordinal()]);
            }
            if (e.getValue().pvp) {
                yaml.set(path + ".pvp-accepted", true);
            }
        }
        if (YamlFiles.save(yaml, file, log)) {
            dirty = false;
        }
    }
}
