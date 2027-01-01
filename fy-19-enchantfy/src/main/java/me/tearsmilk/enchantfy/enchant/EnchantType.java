package me.tearsmilk.enchantfy.enchant;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One enchantment of the books. A book carries one of its steps as its level: 1..10 for looting, 3/5/7 for the drill,
 * 1/2/4 (quarters) for mending.
 */
public final class EnchantType {

    private final String id;
    private final Kind kind;
    private final List<Integer> steps;
    private final Enchantment vanilla;
    private final List<String> items;
    private final Chances chances;
    private final Map<Integer, Chances> byLevel;
    private final ConfigurationSection settings;

    public EnchantType(String id, Kind kind, List<Integer> steps, Enchantment vanilla, List<String> items, Chances chances, Map<Integer, Chances> byLevel, ConfigurationSection settings) {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("no steps");
        }
        this.id = id;
        this.kind = kind;
        this.steps = List.copyOf(steps);
        this.vanilla = vanilla;
        this.items = List.copyOf(items);
        this.chances = chances;
        this.byLevel = Map.copyOf(byLevel);
        this.settings = settings == null ? new MemoryConfiguration() : settings;
    }

    /** The name in files and commands: looting, drill, mending ... */
    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    /** The levels a book may have, lowest first. */
    public List<Integer> steps() {
        return steps;
    }

    /** The enchantment of the game for VANILLA and MENDING, null for CUSTOM. */
    public Enchantment vanilla() {
        return vanilla;
    }

    public int min() {
        return steps.getFirst();
    }

    public int max() {
        return steps.getLast();
    }

    public boolean valid(int level) {
        return steps.contains(level);
    }

    /** The level above, or -1 at the top. */
    public int next(int level) {
        int i = steps.indexOf(level);
        return i < 0 || i + 1 >= steps.size() ? -1 : steps.get(i + 1);
    }

    /** The level below, or -1 at the bottom. */
    public int previous(int level) {
        int i = steps.indexOf(level);
        return i <= 0 ? -1 : steps.get(i - 1);
    }

    public Chances chances(int level) {
        return byLevel.getOrDefault(level, chances);
    }

    /** What the book says: raise, keep, lower in percent. */
    public int[] percent(int level) {
        return chances(level).percent(level == min());
    }

    /**
     * Whether a book of ours with this level can go on an item. Parts of mending never: the whole one is a book of the game.
     */
    public boolean applicable(int level) {
        return valid(level) && kind != Kind.MENDING;
    }

    /** The whole mending: no longer a book of ours but the Mending book of the game. */
    public boolean whole(int level) {
        return kind == Kind.MENDING && level == max();
    }

    /** Free settings of config.yml for the effect (enchants.ID.*): radius, percent-per-level ... */
    public ConfigurationSection settings() {
        return settings;
    }

    /** The own list of items, empty when the game decides. */
    public List<String> items() {
        return Collections.unmodifiableList(items);
    }

    /** Whether it can be put on this item at all. */
    public boolean fits(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getType() == Material.BOOK || item.getType() == Material.ENCHANTED_BOOK) {
            return false;
        }
        if (items.isEmpty()) {
            return vanilla != null && vanilla.canEnchantItem(item);
        }
        return fits(item.getType().name(), items);
    }

    /** DIAMOND_PICKAXE fits [_PICKAXE], [DIAMOND_PICKAXE], [*]. */
    static boolean fits(String material, List<String> items) {
        for (String raw : items) {
            String w = raw.trim().toUpperCase(Locale.ROOT);
            if (w.equals("*") || w.equals(material) || w.startsWith("_") && material.endsWith(w) || w.endsWith("_") && material.startsWith(w)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return id + steps;
    }
}
