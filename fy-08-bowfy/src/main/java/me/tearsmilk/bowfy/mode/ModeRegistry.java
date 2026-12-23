package me.tearsmilk.bowfy.mode;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.util.Compat;
import me.tearsmilk.bowfy.util.Params;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Modes and parts from modes.yml, rarities from config.yml. */
public final class ModeRegistry {

    private final BowFyPlugin plugin;
    private volatile Map<String, Mode> modes = Collections.emptyMap();
    private volatile Map<String, Mode> parts = Collections.emptyMap();
    private volatile Map<String, Rarity> rarities = Collections.emptyMap();

    public ModeRegistry(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        Map<String, Rarity> r = new LinkedHashMap<>();
        ConfigurationSection rs = plugin.getConfig().getConfigurationSection("rarities");
        if (rs != null) {
            for (String id : rs.getKeys(false)) {
                String key = id.toUpperCase(Locale.ROOT);
                r.put(key, new Rarity(key, plugin.messages().raw("names.rarities." + key, rs.getString(id)), r.size()));
            }
        }
        if (r.isEmpty()) {
            r.put("COMMON", new Rarity("COMMON", "&7Common", 0));
        }
        rarities = r;
        parts = section(yaml.getConfigurationSection("parts"), true);
        modes = section(yaml.getConfigurationSection("modes"), false);
        permissions();
    }

    private Map<String, Mode> section(ConfigurationSection s, boolean part) {
        Map<String, Mode> out = new LinkedHashMap<>();
        if (s == null) {
            return out;
        }
        Params draw = new Params(plugin.getConfig().getConfigurationSection("draw"));
        for (String key : s.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            ConfigurationSection one = s.getConfigurationSection(key);
            if (one == null || !id.matches("[a-z0-9_-]+")) {
                plugin.getLogger().warning("modes.yml: '" + key + "' is skipped, an id may have only a-z, 0-9, _ and -");
                continue;
            }
            Params p = new Params(one);
            String name = plugin.messages().raw("names.modes." + id + ".name", p.str("name", id));
            List<String> description = plugin.messages().rawList("names.modes." + id + ".description");
            out.put(id, new Mode(id, part, p, rarity(p.str("rarity", "")), name,
                    description.isEmpty() ? p.strings("description") : description, draw));
        }
        return out;
    }

    /** Every mode gets its own permission node, so permission plugins can list and complete it. */
    private void permissions() {
        PluginManager pm = plugin.getServer().getPluginManager();
        Map<String, Boolean> children = new LinkedHashMap<>();
        PermissionDefault def = plugin.getConfig().getBoolean("modes-need-permission", false) ? PermissionDefault.OP : PermissionDefault.TRUE;
        for (Mode m : modes.values()) {
            String node = "bowfy.mode." + m.id;
            children.put(node, true);
            pm.removePermission(node);
            pm.addPermission(new Permission(node, "Use the mode " + m.id, def));
        }
        pm.removePermission("bowfy.mode.*");
        pm.addPermission(new Permission("bowfy.mode.*", "Use every mode", def, children));
    }

    /** Reports typos once everything is loaded, when other plugins had time to register their own blocks. */
    public void validate() {
        for (Map<String, Mode> group : java.util.Arrays.asList(modes, parts)) {
            for (Mode m : group.values()) {
                for (String trigger : Mode.TRIGGERS) {
                    check(m, trigger, m.actions(trigger));
                }
                if (m.ammo.type == Ammo.Type.ITEM && !Hooks.isCustomRef(m.ammo.item) && Material.matchMaterial(m.ammo.item) == null) {
                    plugin.getLogger().warning("modes.yml: " + m.id + ": unknown ammo item '" + m.ammo.item + "', the mode cannot shoot");
                }
                for (String f : m.flight) {
                    if (plugin.effects().flight(f) == null) {
                        plugin.getLogger().warning("modes.yml: " + m.id + ": unknown flight '" + f + "'");
                    }
                }
                if (!m.trail.isEmpty() && Compat.particle(m.trail) == null) {
                    plugin.getLogger().warning("modes.yml: " + m.id + ": unknown particle '" + m.trail + "'");
                }
            }
        }
    }

    private void check(Mode m, String trigger, List<ActionSpec> list) {
        for (ActionSpec a : list) {
            if (plugin.effects().find(a.type) == null) {
                plugin.getLogger().warning("modes.yml: " + m.id + "." + trigger + ": unknown action '" + a.type
                        + "'. Known: " + String.join(", ", plugin.effects().names()));
            } else if (a.type.equals("spawn") && projectile(a.params.str("use", "")) == null) {
                plugin.getLogger().warning("modes.yml: " + m.id + "." + trigger + ": spawn uses unknown part '" + a.params.str("use", "") + "'");
            } else if (a.type.equals("potion") && Compat.effect(a.params.str("effect", "")) == null) {
                plugin.getLogger().warning("modes.yml: " + m.id + "." + trigger + ": unknown effect '" + a.params.str("effect", "") + "'");
            }
            check(m, trigger, a.nested);
        }
    }

    public Rarity rarity(String id) {
        Rarity r = rarities.get(id.toUpperCase(Locale.ROOT));
        return r != null ? r : rarities.values().iterator().next();
    }

    public Mode get(String id) {
        return id == null ? null : modes.get(id.toLowerCase(Locale.ROOT));
    }

    /** A part or a mode: anything another projectile may launch. */
    public Mode projectile(String id) {
        Mode p = parts.get(id.toLowerCase(Locale.ROOT));
        return p != null ? p : get(id);
    }

    public Collection<Mode> all() {
        return modes.values();
    }

    public List<Mode> sold() {
        List<Mode> out = new ArrayList<>();
        for (Mode m : modes.values()) {
            if (m.sold) {
                out.add(m);
            }
        }
        return out;
    }
}
