package me.tearsmilk.skillsfy.data;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.util.SafeFile;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The best players. Reads are answered from a list that is made anew now and then on the data thread. */
public final class Tops {

    /** One line of a top. */
    public static final class Row {
        public final UUID id;
        public final String name;
        /** The level in the skill, or the sum of all levels. */
        public final int level;
        public final double xp;

        Row(UUID id, String name, int level, double xp) {
            this.id = id;
            this.name = name;
            this.level = level;
            this.xp = xp;
        }
    }

    private static final class Known {
        final String name;
        final Map<String, Double> xp;

        Known(String name, Map<String, Double> xp) {
            this.name = name;
            this.xp = xp;
        }
    }

    private static final class Table {
        List<Row> rows = Collections.emptyList();
        final Map<UUID, Integer> places = new HashMap<>();
    }

    private final SkillsFyPlugin plugin;
    private final File folder;
    private final File file;
    private final ConcurrentHashMap<UUID, Known> known = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> names = new ConcurrentHashMap<>();
    private volatile Map<String, Table> tables = Collections.emptyMap();
    private volatile boolean changed;
    private volatile boolean unsaved;
    private volatile boolean loaded;
    private volatile long period = 60_000;
    private long last;

    Tops(SkillsFyPlugin plugin, File folder) {
        this.plugin = plugin;
        this.folder = folder;
        this.file = new File(plugin.getDataFolder(), "tops.dat");
    }

    void reload() {
        period = Math.max(5, plugin.getConfig().getInt("tops.refresh-seconds")) * 1000L;
        changed = true;
        last = 0;
    }

    // ---------------------------------------------------------------- questions, any thread

    /** @param skill null = all skills together. @param from the first place, from 0 */
    public List<Row> top(String skill, int from, int count) {
        Table t = tables.get(skill == null ? "" : skill);
        if (t == null || from >= t.rows.size()) {
            return Collections.emptyList();
        }
        return t.rows.subList(Math.max(0, from), Math.min(t.rows.size(), from + count));
    }

    /** How many players have anything in this skill (null = any). */
    public int size(String skill) {
        Table t = tables.get(skill == null ? "" : skill);
        return t == null ? 0 : t.rows.size();
    }

    /** From 1, or 0 when he is in no list. */
    public int place(UUID id, String skill) {
        Table t = tables.get(skill == null ? "" : skill);
        return t == null ? 0 : t.places.getOrDefault(id, 0);
    }

    UUID find(String name) {
        return names.get(name.toLowerCase(Locale.ROOT));
    }

    String name(UUID id) {
        Known k = known.get(id);
        return k == null || k.name.isEmpty() ? null : k.name;
    }

    /** Names that begin like this, for the completion of commands. */
    public List<String> names(String begin, int max) {
        List<String> found = new ArrayList<>();
        String b = begin.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, UUID> e : names.entrySet()) {
            if (e.getKey().startsWith(b)) {
                Known k = known.get(e.getValue());
                found.add(k == null ? e.getKey() : k.name);
                if (found.size() >= max) {
                    break;
                }
            }
        }
        return found;
    }

    // ---------------------------------------------------------------- the data thread

    void update(UUID id, Data d) {
        Known was = known.get(id);
        if (was != null && was.xp.equals(d.xp) && was.name.equals(d.name)) {
            return;
        }
        put(id, d.name, d.xp);
        changed = true;
        unsaved = true;
    }

    private void put(UUID id, String name, Map<String, Double> xp) {
        known.put(id, new Known(name, xp));
        if (!name.isEmpty()) {
            names.put(name.toLowerCase(Locale.ROOT), id);
        }
    }

    /** The list of the last time, then every file that is newer than it. */
    void load() {
        long made = 0;
        try {
            if (file.isFile()) {
                for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                    String[] p = line.split("\t");
                    Map<String, Double> xp = new HashMap<>();
                    for (int i = 2; i + 1 < p.length; i += 2) {
                        xp.put(p[i], Double.parseDouble(p[i + 1]));
                    }
                    put(UUID.fromString(p[0]), p[1], xp);
                }
                made = file.lastModified();
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("tops.dat is made anew: " + e);
            known.clear();
            names.clear();
            made = 0;
        }
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        java.util.Set<UUID> there = new java.util.HashSet<>();
        for (File f : files == null ? new File[0] : files) {
            try {
                UUID id = UUID.fromString(f.getName().substring(0, f.getName().length() - 4));
                there.add(id);
                if (f.lastModified() + 2000 >= made || !known.containsKey(id)) {
                    YamlConfiguration y = new YamlConfiguration();
                    y.load(f);
                    Data d = Data.read(y);
                    put(id, d.name, d.xp);
                    unsaved = true;
                }
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                plugin.getLogger().warning("players/" + f.getName() + " is not in the tops: " + e.getMessage());
            }
        }
        known.keySet().removeIf(id -> !there.contains(id));
        names.values().removeIf(id -> !known.containsKey(id));
        loaded = true;
        changed = true;
        last = 0;
        tick();
    }

    void tick() {
        long now = System.currentTimeMillis();
        if (!loaded || !changed || now - last < period) {
            return;
        }
        last = now;
        changed = false;
        Collection<Skill> skills = plugin.engine().skills();
        Map<String, Table> next = new HashMap<>();
        List<Row> all = new ArrayList<>();
        Map<String, List<Row>> each = new HashMap<>();
        known.forEach((id, k) -> {
            int sum = 0;
            double xp = 0;
            for (Skill s : skills) {
                double have = k.xp.getOrDefault(s.id, 0.0);
                if (have > 0) {
                    int level = s.level(have);
                    sum += level;
                    xp += have;
                    each.computeIfAbsent(s.id, i -> new ArrayList<>()).add(new Row(id, k.name, level, have));
                }
            }
            if (xp > 0) {
                all.add(new Row(id, k.name, sum, xp));
            }
        });
        next.put("", table(all));
        each.forEach((skill, rows) -> next.put(skill, table(rows)));
        tables = next;
        save();
    }

    private static Table table(List<Row> rows) {
        Row[] sorted = rows.toArray(new Row[0]);
        Arrays.sort(sorted, (a, b) -> a.level != b.level ? Integer.compare(b.level, a.level) : a.xp != b.xp ? Double.compare(b.xp, a.xp) : a.id.compareTo(b.id));
        Table t = new Table();
        t.rows = Collections.unmodifiableList(Arrays.asList(sorted));
        for (int i = 0; i < sorted.length; i++) {
            t.places.put(sorted[i].id, i + 1);
        }
        return t;
    }

    void save() {
        if (!loaded || !unsaved) {
            return;
        }
        unsaved = false;
        StringBuilder b = new StringBuilder();
        known.forEach((id, k) -> {
            b.append(id).append('\t').append(k.name);
            k.xp.forEach((skill, xp) -> b.append('\t').append(skill).append('\t').append(xp));
            b.append('\n');
        });
        try {
            SafeFile.write(file, b.toString());
        } catch (IOException e) {
            unsaved = true;
            plugin.getLogger().warning("tops.dat could not be saved: " + e.getMessage());
        }
    }
}
