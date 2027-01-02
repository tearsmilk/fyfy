package me.tearsmilk.enchantfy.loot;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootTable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/** Our books in loot of the game, by config.yml (loot). */
public final class LootBooks implements Listener {

    /** One kind of book and how often it comes. */
    public record Entry(String id, int level, double weight) {}

    private final EnchantFyPlugin plugin;
    private volatile Map<String, Double> tables = Collections.emptyMap();
    private volatile List<Entry> books = Collections.emptyList();

    public LootBooks(EnchantFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param loot loot of config.yml */
    public void load(ConfigurationSection loot, Registry registry, List<String> problems) {
        Map<String, Double> t = new LinkedHashMap<>();
        List<Entry> b = new ArrayList<>();
        if (loot != null && loot.getBoolean("enabled", false)) {
            ConfigurationSection ts = loot.getConfigurationSection("tables");
            if (ts != null) {
                for (String k : ts.getKeys(false)) {
                    double chance = ts.getDouble(k, -1);
                    if (chance < 0 || chance > 100) {
                        problems.add("config.yml, loot.tables." + k + ": \"" + ts.get(k) + "\" is not a chance from 0 to 100");
                        continue;
                    }
                    t.put(k.toLowerCase(Locale.ROOT).contains(":") ? k.toLowerCase(Locale.ROOT) : "minecraft:" + k.toLowerCase(Locale.ROOT), chance);
                }
            }
            ConfigurationSection bs = loot.getConfigurationSection("books");
            if (bs != null) {
                for (String k : bs.getKeys(false)) {
                    Entry e = entry(k, bs.getDouble(k, 0));
                    EnchantType type = e == null ? null : registry.get(e.id());
                    if (e == null || e.weight() <= 0) {
                        problems.add("config.yml, loot.books." + k + ": write it as enchant-level: weight, like looting-1: 10");
                    } else if (type == null) {
                        continue; // switched off
                    } else if (!type.valid(e.level())) {
                        problems.add("config.yml, loot.books." + k + ": " + e.id() + " has the levels " + type.steps());
                    } else {
                        b.add(e);
                    }
                }
            }
        }
        tables = Collections.unmodifiableMap(t);
        books = List.copyOf(b);
    }

    /** "sweeping_edge-1" with a weight. */
    static Entry entry(String key, double weight) {
        int dash = key.lastIndexOf('-');
        if (dash <= 0) {
            return null;
        }
        try {
            return new Entry(key.substring(0, dash).toLowerCase(Locale.ROOT), Integer.parseInt(key.substring(dash + 1)), weight);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** One of them by their weights; null when there are none. */
    static Entry pick(List<Entry> books, DoubleSupplier roll) {
        double all = 0;
        for (Entry e : books) {
            all += e.weight();
        }
        if (all <= 0) {
            return null;
        }
        double at = roll.getAsDouble() * all;
        for (Entry e : books) {
            at -= e.weight();
            if (at < 0) {
                return e;
            }
        }
        return books.getLast();
    }

    /** A book for this table, or null (not in the list, or not this time). */
    private ItemStack roll(LootTable table) {
        if (table == null || books.isEmpty()) {
            return null;
        }
        Double chance = tables.get(table.getKey().toString());
        if (chance == null || ThreadLocalRandom.current().nextDouble(100) >= chance) {
            return null;
        }
        Entry e = pick(books, () -> ThreadLocalRandom.current().nextDouble());
        EnchantType t = e == null ? null : plugin.registry().get(e.id());
        return t == null || !t.valid(e.level()) ? null : plugin.books().create(t, e.level());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLoot(LootGenerateEvent e) {
        ItemStack book = roll(e.getLootTable());
        if (book != null) {
            List<ItemStack> loot = new ArrayList<>(e.getLoot());
            loot.add(book);
            e.setLoot(loot);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVault(BlockDispenseLootEvent e) {
        ItemStack book = roll(e.getLootTable());
        if (book != null) {
            List<ItemStack> loot = new ArrayList<>(e.getDispensedLoot());
            loot.add(book);
            e.setDispensedLoot(loot);
        }
    }

    public Map<String, Double> tables() {
        return tables;
    }

    public List<Entry> books() {
        return books;
    }
}
