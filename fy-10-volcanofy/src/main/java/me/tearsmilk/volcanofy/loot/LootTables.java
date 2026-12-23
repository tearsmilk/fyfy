package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.util.ItemCodec;
import me.tearsmilk.volcanofy.util.Params;
import me.tearsmilk.volcanofy.util.Problems;
import me.tearsmilk.volcanofy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** All lists of loot.yml, and the changes the editor makes in them. */
public final class LootTables {

    private final VolcanoFyPlugin plugin;
    private final SavedItems saved;
    private YamlConfiguration yaml = new YamlConfiguration();
    private volatile Map<String, LootTable> tables = Collections.emptyMap();
    private String language = "ru_ru";

    public LootTables(VolcanoFyPlugin plugin, SavedItems saved) {
        this.plugin = plugin;
        this.saved = saved;
    }

    public synchronized void load(YamlConfiguration file, Problems problems) {
        yaml = file;
        language = problems.language;
        Map<String, LootTable> out = new LinkedHashMap<>();
        ConfigurationSection all = yaml.getConfigurationSection("tables");
        if (all != null) {
            for (String key : all.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                out.put(id, read(id, key, problems));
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
        tables = out;
    }

    private LootTable read(String id, String key, Problems problems) {
        Params p = new Params(yaml.getConfigurationSection("tables." + key), "loot.yml, " + key, problems);
        String title = p.text("name", id);
        p.has("entries");
        p.finish();
        return LootTable.read(id, title, lines(key), "loot.yml, " + key, problems);
    }

    private List<Map<String, Object>> lines(String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<?, ?> m : yaml.getMapList("tables." + key + ".entries")) {
            Map<String, Object> line = new LinkedHashMap<>();
            m.forEach((k, v) -> line.put(String.valueOf(k), v));
            out.add(line);
        }
        return out;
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
    public synchronized boolean add(String table, ItemStack item) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("item", ItemCodec.write(item));
        line.put("amount", item.getAmount());
        line.put("weight", 10);
        return edit(table, lines -> lines.add(line));
    }

    /** Put an item saved under a name at the end of a list. */
    synchronized boolean addSaved(String table, String name, int amount) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("item", "saved:" + name);
        line.put("amount", amount);
        line.put("weight", 10);
        return edit(table, lines -> lines.add(line));
    }

    /** Put money at the end of a list. */
    public synchronized boolean addMoney(String table, double min, double max) {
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
    public synchronized boolean set(String table, LootTable.Entry was, String key, Object value) {
        LootTable t = get(table);
        int i = t == null ? -1 : t.entries.indexOf(was);
        return i >= 0 && edit(table, lines -> {
            Map<String, Object> line = lines.get(i);
            if (value == null) {
                line.remove(key);
            } else {
                line.put(key, value);
            }
        });
    }

    public synchronized boolean remove(String table, LootTable.Entry was) {
        LootTable t = get(table);
        int i = t == null ? -1 : t.entries.indexOf(was);
        return i >= 0 && edit(table, lines -> lines.remove(i));
    }

    /** A new empty list. False when the id is taken or not made of a-z, 0-9, _ and -. */
    public synchronized boolean create(String id) {
        if (!id.matches("[a-z0-9_-]{1,32}") || tables.containsKey(id)) {
            return false;
        }
        yaml.set("tables." + id + ".entries", new ArrayList<>());
        Map<String, LootTable> out = new LinkedHashMap<>(tables);
        out.put(id, new LootTable(id, id, Collections.emptyList()));
        tables = out;
        save();
        return true;
    }

    private boolean edit(String table, java.util.function.Consumer<List<Map<String, Object>>> change) {
        LootTable old = get(table);
        String key = null;
        ConfigurationSection all = yaml.getConfigurationSection("tables");
        for (String k : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            key = k.equalsIgnoreCase(table) ? k : key;
        }
        if (old == null || key == null) {
            return false;
        }
        List<Map<String, Object>> lines = lines(key);
        change.accept(lines);
        yaml.set("tables." + key + ".entries", lines);
        Map<String, LootTable> out = new LinkedHashMap<>(tables);
        out.put(old.id, LootTable.read(old.id, old.title, lines, "loot.yml, " + key, new Problems(language)));
        tables = out;
        save();
        return true;
    }

    private void save() {
        String text = yaml.saveToString();
        plugin.io(() -> {
            File file = new File(plugin.getDataFolder(), "loot.yml");
            try {
                SafeFile.writeYaml(file, text);
            } catch (IOException e) {
                plugin.trouble("Writing loot.yml", e);
            }
        });
    }
}
