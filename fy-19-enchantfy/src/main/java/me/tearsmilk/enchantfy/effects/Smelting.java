package me.tearsmilk.enchantfy.effects;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** What autosmelt turns into what (enchants.autosmelt.smelt in config.yml), with the furnace experience per item. */
public final class Smelting {

    public record Rule(Material to, double xp) {
    }

    private static final Map<Material, Rule> DEFAULTS = new EnumMap<>(Material.class);

    static {
        rule(Material.RAW_IRON, Material.IRON_INGOT, 0.7);
        rule(Material.IRON_ORE, Material.IRON_INGOT, 0.7);
        rule(Material.DEEPSLATE_IRON_ORE, Material.IRON_INGOT, 0.7);
        rule(Material.RAW_GOLD, Material.GOLD_INGOT, 1.0);
        rule(Material.GOLD_ORE, Material.GOLD_INGOT, 1.0);
        rule(Material.DEEPSLATE_GOLD_ORE, Material.GOLD_INGOT, 1.0);
        rule(Material.RAW_COPPER, Material.COPPER_INGOT, 0.7);
        rule(Material.COPPER_ORE, Material.COPPER_INGOT, 0.7);
        rule(Material.DEEPSLATE_COPPER_ORE, Material.COPPER_INGOT, 0.7);
        rule(Material.ANCIENT_DEBRIS, Material.NETHERITE_SCRAP, 2.0);
    }

    private static void rule(Material from, Material to, double xp) {
        DEFAULTS.put(from, new Rule(to, xp));
    }

    private final Map<Material, Rule> rules;

    private Smelting(Map<Material, Rule> rules) {
        this.rules = rules;
    }

    /** The table of the section (smelt: {RAW_IRON: {to: IRON_INGOT, xp: 0.7}}), the built-in one when it is not there. */
    public static Smelting of(ConfigurationSection settings, List<String> problems) {
        return of(settings, problems, n -> {
            Material m = Material.matchMaterial(n);
            return m != null && m.isItem() && !m.isAir() ? m : null;
        });
    }

    /** item: an item by its name, null when there is none such. */
    static Smelting of(ConfigurationSection settings, List<String> problems, Function<String, Material> item) {
        ConfigurationSection s = settings == null ? null : settings.getConfigurationSection("smelt");
        if (s == null) {
            return new Smelting(Collections.unmodifiableMap(new EnumMap<>(DEFAULTS)));
        }
        Map<Material, Rule> out = new EnumMap<>(Material.class);
        for (String key : s.getKeys(false)) {
            Material from = item.apply(key.toUpperCase(Locale.ROOT));
            String toName = s.isConfigurationSection(key) ? s.getString(key + ".to") : s.getString(key);
            Material to = toName == null ? null : item.apply(toName.toUpperCase(Locale.ROOT));
            if (from == null || to == null) {
                problems.add("config.yml enchants.autosmelt.smelt." + key + ": unknown item, skipped");
                continue;
            }
            double xp = s.isConfigurationSection(key) ? Math.max(0, s.getDouble(key + ".xp", 0)) : 0;
            out.put(from, new Rule(to, xp));
        }
        return new Smelting(Collections.unmodifiableMap(out));
    }

    /** Whether the drops of this block melt: it is an ore or stands in the table itself. */
    public boolean source(Material block) {
        return block.name().endsWith("_ORE") || rules.containsKey(block);
    }

    /** Null when it does not melt. */
    public Rule get(Material from) {
        return rules.get(from);
    }

    public Map<Material, Rule> all() {
        return rules;
    }
}
