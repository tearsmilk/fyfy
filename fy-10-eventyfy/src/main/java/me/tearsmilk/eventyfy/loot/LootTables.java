package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.util.ItemCodec;
import me.tearsmilk.eventyfy.util.OwnedYaml;
import me.tearsmilk.eventyfy.util.Params;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.logging.Logger;

/** All lists of loot.yml, and the changes the editor makes in them. */
public final class LootTables {

    private final OwnedYaml file;
    private final SavedItems saved;
    private volatile Map<String, LootTable> tables = Collections.emptyMap();
    private volatile String language = "ru_ru";

    LootTables(OwnedYaml file, SavedItems saved, Logger logger) {
        this.file = file;
        this.saved = saved;
        file.onTaken(() -> {
            Problems problems = new Problems(language);
            show(problems);
            problems.list().forEach(logger::warning);
        });
    }

    public void load(Problems problems) {
        language = problems.language;
        file.load();
        show(problems);
    }

    /** Write what could not be written before. */
    void flush() {
        file.flush();
    }

    /** Make the lists from what the file says now. */
    private synchronized void show(Problems problems) {
        tables = file.get(yaml -> all(yaml, problems));
    }

    private Map<String, LootTable> all(YamlConfiguration yaml, Problems problems) {
        Map<String, LootTable> out = new LinkedHashMap<>();
        ConfigurationSection all = yaml.getConfigurationSection("tables");
        if (all != null) {
            for (String key : all.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                out.put(id, read(yaml, id, key, problems));
            }
        }
        if (out.isEmpty()) {
            problems.add("loot.yml", "has no lists under 'tables', volcanoes throw out nothing");
        }
        for (LootTable t : out.values()) {
            for (int i = 0; i < t.entries.size(); i++) {
                LootTable.Entry e = t.entries.get(i);
                e.check(new Params(null, "loot.yml, " + t.id + ", line " + (i + 1), problems), saved::get, out.keySet());
            }
        }
        return out;
    }

    private static LootTable read(YamlConfiguration yaml, String id, String key, Problems problems) {
        if (!yaml.isConfigurationSection("tables." + key)) {
            problems.add("loot.yml, " + key, "is no list: it needs 'entries:' with lines like - {item: DIAMOND, weight: 10}. It stays in the file but is not used");
        }
        Params p = new Params(yaml.getConfigurationSection("tables." + key), "loot.yml, " + key, problems);
        String title = p.text("name", id);
        p.has("entries");
        p.finish();
        List<Map<String, Object>> good = new ArrayList<>();
        for (Object line : lines(yaml, key)) {
            if (map(line) != null) {
                good.add(map(line));
            } else {
                problems.add("loot.yml, " + key, "'" + line + "' is no line like {item: DIAMOND, weight: 10}. It stays in the file but is not used");
            }
        }
        return LootTable.read(id, title, good, "loot.yml, " + key, problems);
    }

    /**
     * Everything under "entries" in the order of the file. A line is a map; what is something else cannot be used
     * but belongs to the owner and stays. One line does not need a list.
     */
    private static List<Object> lines(YamlConfiguration yaml, String key) {
        Object entries = plain(yaml.get("tables." + key + ".entries"));
        List<Object> out = new ArrayList<>();
        for (Object line : entries instanceof List ? (List<?>) entries : entries == null ? Collections.emptyList() : Collections.singletonList(entries)) {
            out.add(plain(line));
        }
        return out;
    }

    /** A map for a section or a map, everything else as it is. */
    private static Object plain(Object value) {
        Map<?, ?> map = value instanceof ConfigurationSection ? ((ConfigurationSection) value).getValues(false) : value instanceof Map ? (Map<?, ?>) value : null;
        if (map == null) {
            return value;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), plain(v)));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object line) {
        return line instanceof Map ? (Map<String, Object>) line : null;
    }

    public Set<String> ids() {
        return Collections.unmodifiableSet(tables.keySet());
    }

    /** Null when there is no such list. */
    public LootTable get(String id) {
        return id == null ? null : tables.get(id.toLowerCase(Locale.ROOT));
    }

    public ItemStack icon(LootTable.Entry e) {
        return e.icon(saved::get);
    }

    // ---------------------------------------------------------------- the editor

    /** Put an item with everything on it at the end of a list. False when there is no such list. */
    public boolean add(String table, ItemStack item) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("item", ItemCodec.write(item));
        line.put("amount", item.getAmount());
        line.put("weight", 10);
        return edit(table, lines -> lines.add(line));
    }

    /** Put an item saved under a name at the end of a list. */
    boolean addSaved(String table, String name, int amount) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("item", "saved:" + name);
        line.put("amount", amount);
        line.put("weight", 10);
        return edit(table, lines -> lines.add(line));
    }

    /** Put money at the end of a list. */
    public boolean addMoney(String table, double min, double max) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("money", plain(min) + (max > min ? "-" + plain(max) : ""));
        line.put("weight", 10);
        return edit(table, lines -> lines.add(line));
    }

    private static String plain(double value) {
        return new java.math.BigDecimal(value).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /**
     * Change one setting of a line: "amount" (3 or "2-5"), "weight", "chance", "rare", "money"...
     *
     * @param was the line the editor saw; nothing happens when somebody has changed it meanwhile
     * @param value null takes the setting away
     */
    public boolean set(String table, LootTable.Entry was, String key, Object value) {
        return current(table, was) && edit(table, lines -> {
            int i = find(lines, was.source);
            if (i < 0) {
                return false;
            }
            Map<String, Object> line = map(lines.get(i));
            if (value == null) {
                line.remove(key);
            } else {
                line.put(key, value);
            }
            return true;
        });
    }

    public boolean remove(String table, LootTable.Entry was) {
        return current(table, was) && edit(table, lines -> {
            int i = find(lines, was.source);
            return i >= 0 && lines.remove(i) != null;
        });
    }

    private boolean current(String table, LootTable.Entry was) {
        LootTable t = get(table);
        return t != null && t.entries.contains(was);
    }

    /** By what is in it: the owner may have moved it to another place in the file. Two equal lines are the same to everybody. */
    private static int find(List<Object> lines, Map<String, Object> line) {
        for (int i = 0; i < lines.size(); i++) {
            if (map(lines.get(i)) != null && new TreeMap<>(map(lines.get(i))).toString().equals(new TreeMap<>(line).toString())) {
                return i;
            }
        }
        return -1;
    }

    /** A new empty list. False when the id is taken or not made of a-z, 0-9, _ and -. */
    public boolean create(String id) {
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            return false;
        }
        boolean ok = file.change(yaml -> {
            if (key(yaml, id) != null || yaml.get("tables") != null && !yaml.isConfigurationSection("tables")) {
                return false;
            }
            yaml.set("tables." + id + ".entries", new ArrayList<>());
            return true;
        });
        if (ok) {
            show(id);
        }
        return ok;
    }

    /** The name of the list as it is written in the file, null when there is none. */
    private static String key(YamlConfiguration yaml, String table) {
        ConfigurationSection all = yaml.getConfigurationSection("tables");
        String key = null;
        for (String k : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            key = k.equalsIgnoreCase(table) ? k : key;
        }
        return key;
    }

    private boolean edit(String table, Function<List<Object>, Boolean> change) {
        boolean ok = get(table) != null && file.change(yaml -> {
            String key = key(yaml, table);
            List<Object> lines = key == null || !yaml.isConfigurationSection("tables." + key) ? null : lines(yaml, key);
            if (lines == null || !change.apply(lines)) {
                return false;
            }
            yaml.set("tables." + key + ".entries", lines);
            return true;
        });
        if (ok) {
            show(table);
        }
        return ok;
    }

    /** Make one list again, the others stay as they are: an open editor knows its line by the object. */
    private synchronized void show(String table) {
        Map<String, LootTable> out = new LinkedHashMap<>(tables);
        String id = table.toLowerCase(Locale.ROOT);
        LootTable now = file.get(yaml -> {
            String key = key(yaml, id);
            return key == null ? null : read(yaml, id, key, new Problems(language));
        });
        if (now != null) {
            out.put(id, now);
            tables = out;
        }
    }
}
