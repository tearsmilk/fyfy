package me.tearsmilk.bowfy.bow;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.util.Params;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Bows from bows.yml. */
public final class BowRegistry {

    private final BowFyPlugin plugin;
    private volatile Map<String, BowType> bows = Collections.emptyMap();

    public BowRegistry(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        Map<String, BowType> out = new LinkedHashMap<>();
        ConfigurationSection s = yaml.getConfigurationSection("bows");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                ConfigurationSection one = s.getConfigurationSection(key);
                if (one == null) {
                    plugin.getLogger().warning("bows.yml: '" + key + "' is not a section, skipped");
                    continue;
                }
                Params p = new Params(one);
                List<String> description = plugin.messages().rawList("names.bows." + id + ".description");
                BowType t = new BowType(id, p, plugin.modes().rarity(p.str("rarity", "")),
                        plugin.messages().raw("names.bows." + id + ".name", p.str("name", id)),
                        description.isEmpty() ? p.strings("description") : description);
                for (List<String> list : java.util.Arrays.asList(t.modes, t.allowed)) {
                    for (String m : list) {
                        if (plugin.modes().get(m) == null) {
                            plugin.getLogger().warning("bows.yml: " + id + ": there is no mode '" + m + "'");
                        }
                    }
                }
                if (t.modes.isEmpty()) {
                    plugin.getLogger().warning("bows.yml: " + id + " has no starting modes and cannot shoot until one is unlocked");
                }
                out.put(id, t);
            }
        }
        bows = out;
    }

    public BowType get(String id) {
        return id == null ? null : bows.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<BowType> all() {
        return bows.values();
    }

    public List<BowType> sold() {
        List<BowType> out = new ArrayList<>();
        for (BowType t : bows.values()) {
            if (t.sold) {
                out.add(t);
            }
        }
        return out;
    }
}
