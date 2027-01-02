package me.tearsmilk.enchantfy.enchant;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** All enchantments of the books, from config.yml (enchants). The ones switched off are not here. */
public final class Registry {

    /** Our own ones: no enchantment of the game behind them. */
    public static final List<String> CUSTOM = List.of("drill", "magnet", "autosmelt", "farmer");

    private volatile Map<String, EnchantType> types = Collections.emptyMap();

    /** @param section enchants of config.yml */
    public void load(ConfigurationSection section, List<String> problems) {
        load(section, problems, Registry::gameEnchantment);
    }

    static Enchantment gameEnchantment(String key) {
        NamespacedKey k = NamespacedKey.fromString(key.toLowerCase(Locale.ROOT));
        return k == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(k);
    }

    /** @param game finds an enchantment of the game by its key; null = unknown */
    public void load(ConfigurationSection section, List<String> problems, Function<String, Enchantment> game) {
        Map<String, EnchantType> out = new LinkedHashMap<>();
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(id);
                String where = "config.yml, enchants." + id;
                if (s == null) {
                    problems.add(where + ": is not a section");
                    continue;
                }
                if (!s.getBoolean("enabled", true)) {
                    continue;
                }
                String key = id.toLowerCase(Locale.ROOT);
                if (!key.matches("[a-z0-9_]{1,32}")) {
                    problems.add(where + ": the name may have only a-z, 0-9 and _");
                    continue;
                }
                List<Integer> steps = new ArrayList<>();
                for (Object o : s.getList("steps", List.of())) {
                    try {
                        int n = Integer.parseInt(String.valueOf(o).trim());
                        if (n >= 1 && n <= 255 && (steps.isEmpty() || n > steps.getLast())) {
                            steps.add(n);
                            continue;
                        }
                    } catch (NumberFormatException e) {
                        // reported below
                    }
                    problems.add(where + ".steps: \"" + o + "\" is not a level from 1 to 255 above the one before it");
                }
                if (steps.isEmpty()) {
                    problems.add(where + ".steps: no levels, it is off");
                    continue;
                }
                String vanillaKey = s.getString("vanilla", "");
                Enchantment vanilla = null;
                Kind kind = Kind.CUSTOM;
                if (!vanillaKey.isEmpty()) {
                    vanilla = game.apply(vanillaKey);
                    if (vanilla == null) {
                        problems.add(where + ".vanilla: the game has no enchantment \"" + vanillaKey + "\", it is off");
                        continue;
                    }
                    kind = vanillaKey.toLowerCase(Locale.ROOT).replace("minecraft:", "").equals("mending") ? Kind.MENDING : Kind.VANILLA;
                } else if (!CUSTOM.contains(key)) {
                    problems.add(where + ": neither an enchantment of the game (vanilla: ...) nor one of ours (" + String.join(", ", CUSTOM) + "), it is off");
                    continue;
                }
                if (kind == Kind.MENDING && steps.size() < 2) {
                    problems.add(where + ".steps: mending needs its parts and the whole, like [1, 2, 4]");
                }
                Chances usual = chances(s.getConfigurationSection("chances"), Chances.DEFAULT);
                Map<Integer, Chances> byLevel = new HashMap<>();
                ConfigurationSection levels = s.getConfigurationSection("levels");
                if (levels != null) {
                    for (String l : levels.getKeys(false)) {
                        try {
                            byLevel.put(Integer.parseInt(l), chances(levels.getConfigurationSection(l), usual));
                        } catch (NumberFormatException e) {
                            problems.add(where + ".levels: \"" + l + "\" is not a level");
                        }
                    }
                }
                out.put(key, new EnchantType(key, kind, steps, vanilla, s.getStringList("items"), usual, byLevel, s));
            }
        }
        types = Collections.unmodifiableMap(out);
    }

    private static Chances chances(ConfigurationSection s, Chances def) {
        if (s == null) {
            return def;
        }
        return new Chances(s.getDouble("raise", def.raise()), s.getDouble("keep", def.keep()), s.getDouble("lower", def.lower()));
    }

    /** Null when there is none (or it is switched off). */
    public EnchantType get(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    /** In the order of config.yml. */
    public Collection<EnchantType> all() {
        return types.values();
    }

    /** The one that is this enchantment of the game, or null. */
    public EnchantType of(Enchantment game) {
        for (EnchantType t : types.values()) {
            if (game.equals(t.vanilla())) {
                return t;
            }
        }
        return null;
    }

    public List<String> ids() {
        return new ArrayList<>(types.keySet());
    }
}
