package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.fight.FightResult;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Numbers of players and records of bosses, in stats.yml. Any thread. */
public final class Stats {

    public enum Order { KILLS, WINS, DAMAGE }

    /** Immutable. */
    public static final class Row {
        public final UUID id;
        public final String name;
        /** Victories with at least the minimum part. */
        public final int kills;
        /** First places in victories. */
        public final int wins;
        public final int lastHits;
        public final double damage;

        Row(UUID id, String name, int kills, int wins, int lastHits, double damage) {
            this.id = id;
            this.name = name;
            this.kills = kills;
            this.wins = wins;
            this.lastHits = lastHits;
            this.damage = damage;
        }

        double by(Order o) {
            return o == Order.KILLS ? kills : o == Order.WINS ? wins : damage;
        }
    }

    /** Immutable. */
    public static final class Record {
        public final int kills;
        /** The fastest victory. */
        public final long seconds;
        public final String best;
        public final int players;

        Record(int kills, long seconds, String best, int players) {
            this.kills = kills;
            this.seconds = seconds;
            this.best = best;
            this.players = players;
        }
    }

    private final BossFyPlugin plugin;
    private final File file;
    private final Map<UUID, Row> rows = new HashMap<>();
    private final Map<String, Record> records = new HashMap<>();
    private final Map<Order, List<Row>> sorted = new HashMap<>();

    Stats(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
    }

    synchronized void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            File copy = new File(file.getParentFile(), "stats-broken-" + System.currentTimeMillis() + ".yml");
            plugin.getLogger().severe("stats.yml cannot be read and is kept as " + copy.getName() + (file.renameTo(copy) ? "" : " (renaming failed)") + ": " + e.getMessage());
            return;
        }
        ConfigurationSection p = y.getConfigurationSection("players");
        for (String id : p == null ? Collections.<String>emptySet() : p.getKeys(false)) {
            try {
                UUID u = UUID.fromString(id);
                rows.put(u, new Row(u, String.valueOf(p.getString(id + ".name")), p.getInt(id + ".kills"), p.getInt(id + ".wins"),
                        p.getInt(id + ".last-hits"), p.getDouble(id + ".damage")));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("stats.yml: skipped a bad id " + id);
            }
        }
        ConfigurationSection b = y.getConfigurationSection("bosses");
        for (String id : b == null ? Collections.<String>emptySet() : b.getKeys(false)) {
            records.put(id, new Record(b.getInt(id + ".kills"), b.getLong(id + ".seconds"), String.valueOf(b.getString(id + ".best")), b.getInt(id + ".players")));
        }
    }

    synchronized void add(FightResult r, double minimum) {
        if (r.outcome == FightResult.Outcome.STOPPED || r.ranking.isEmpty()) {
            return;
        }
        boolean killed = r.outcome == FightResult.Outcome.KILLED;
        for (DamageLedger.Share s : r.ranking) {
            Row old = rows.getOrDefault(s.id, new Row(s.id, s.name, 0, 0, 0, 0));
            rows.put(s.id, new Row(s.id, s.name, old.kills + (killed && s.part >= minimum - 1e-9 ? 1 : 0), old.wins + (killed && s.place == 1 ? 1 : 0),
                    old.lastHits + (s.id.equals(r.lastHit) ? 1 : 0), Math.round((old.damage + s.damage) * 10) / 10.0));
        }
        if (killed) {
            Record old = records.get(r.boss.id);
            boolean faster = old == null || r.seconds < old.seconds;
            records.put(r.boss.id, new Record(old == null ? 1 : old.kills + 1, faster ? r.seconds : old.seconds,
                    faster ? r.ranking.get(0).name : old.best, faster ? r.ranking.size() : old.players));
        }
        sorted.clear();
        save();
    }

    /** The player has a new id: his numbers are added to what is there. */
    synchronized boolean move(UUID from, UUID to) {
        Row old = rows.remove(from);
        if (old == null) {
            return false;
        }
        Row now = rows.getOrDefault(to, new Row(to, old.name, 0, 0, 0, 0));
        rows.put(to, new Row(to, now.name, now.kills + old.kills, now.wins + old.wins, now.lastHits + old.lastHits,
                Math.round((now.damage + old.damage) * 10) / 10.0));
        sorted.clear();
        save();
        return true;
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Row r : rows.values()) {
            String k = "players." + r.id + ".";
            y.set(k + "name", r.name);
            y.set(k + "kills", r.kills);
            y.set(k + "wins", r.wins);
            y.set(k + "last-hits", r.lastHits);
            y.set(k + "damage", r.damage);
        }
        records.forEach((id, r) -> {
            y.set("bosses." + id + ".kills", r.kills);
            y.set("bosses." + id + ".seconds", r.seconds);
            y.set("bosses." + id + ".best", r.best);
            y.set("bosses." + id + ".players", r.players);
        });
        plugin.io(() -> {
            try {
                SafeFile.write(file, y.saveToString());
            } catch (IOException e) {
                plugin.trouble("Writing stats.yml", e);
            }
        });
    }

    /** Never null. */
    public synchronized Row of(UUID id, String name) {
        Row r = rows.get(id);
        return r != null ? r : new Row(id, name, 0, 0, 0, 0);
    }

    /** Null when nobody has beaten this boss. */
    public synchronized Record record(String boss) {
        return records.get(boss);
    }

    /** The best first, without those who have nothing. */
    public synchronized List<Row> top(Order o) {
        return sorted.computeIfAbsent(o, k -> {
            List<Row> all = new ArrayList<>(rows.values());
            all.removeIf(r -> r.by(o) <= 0);
            all.sort((a, b) -> a.by(o) != b.by(o) ? Double.compare(b.by(o), a.by(o)) : a.name.compareTo(b.name));
            return Collections.unmodifiableList(all);
        });
    }

    /** From 1, or 0 when the player has nothing. */
    public int place(UUID id, Order o) {
        int n = 0;
        for (Row r : top(o)) {
            n++;
            if (r.id.equals(id)) {
                return n;
            }
        }
        return 0;
    }

    /** Somebody who has fought here before, by name. */
    synchronized UUID find(String name) {
        String low = name.toLowerCase(Locale.ROOT);
        return rows.values().stream().filter(r -> r.name.toLowerCase(Locale.ROOT).equals(low)).map(r -> r.id).findFirst().orElse(null);
    }
}
