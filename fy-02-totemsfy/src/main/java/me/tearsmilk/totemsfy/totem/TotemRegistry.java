package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.util.Compat;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads totems.yml and reports mistakes in it with the totem's id. */
public final class TotemRegistry {

    private final TotemsFyPlugin plugin;
    private volatile Map<String, Totem> totems = Collections.emptyMap();

    public TotemRegistry(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public Totem get(String id) {
        return id == null ? null : totems.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<Totem> all() {
        return totems.values();
    }

    public void load(YamlConfiguration yaml) {
        Map<String, Totem> out = new LinkedHashMap<>();
        ConfigurationSection root = yaml.getConfigurationSection("totems");
        if (root != null) {
            for (String id : root.getKeys(false)) {
                ConfigurationSection s = root.getConfigurationSection(id);
                if (s != null && s.getBoolean("enabled", true)) {
                    Totem t = read(id.toLowerCase(Locale.ROOT), s, out.size() + 1);
                    out.put(t.id, t);
                }
            }
        }
        totems = Collections.unmodifiableMap(out);
    }

    private Totem read(String id, ConfigurationSection s, int position) {
        Totem t = new Totem();
        t.id = id;
        t.number = s.getInt("number", position);
        t.name = s.isString("name") ? s.getString("name") : plugin.messages().raw("totems." + id + ".name", id);
        t.description = s.contains("description") ? s.getStringList("description")
                : plugin.messages().rawList("totems." + id + ".description");
        t.color = s.getString("color", "#FFD447");
        t.item = s.getString("item", "TOTEM_OF_UNDYING");
        t.customModelData = s.getInt("custom-model-data", 0);
        t.itemModel = s.getString("item-model", "");
        t.glint = s.getBoolean("glint", false);
        t.charges = Math.max(1, s.getInt("charges", 3));
        t.cooldownSeconds = Math.max(0D, s.getDouble("cooldown", 0D));
        t.freeChargeChance = Math.max(0D, Math.min(100D, s.getDouble("free-charge-chance", 0D)));
        t.vanillaEffects = s.getBoolean("vanilla-effects", true);
        t.voidSave = s.getBoolean("void-save", false);
        t.particle = s.getString("particle", "totem_of_undying");
        t.particleCount = Math.max(0, Math.min(500, s.getInt("particle-count", 60)));
        if (t.particleCount > 0 && Compat.particle(t.particle) == null) {
            plugin.getLogger().warning("totems.yml: " + id + ": unknown particle '" + t.particle + "' on this server version");
        }
        t.sound = s.getString("sound", "");
        t.pitch = (float) s.getDouble("pitch", 1D);
        t.inShop = s.getBoolean("shop.enabled", true);
        t.price = Math.max(0D, s.getDouble("shop.price", 1000D));
        t.currency = s.getString("shop.currency", "default");
        t.screen = screen(t, s);

        List<Totem.Ability> abilities = new ArrayList<>();
        for (Map<?, ?> raw : s.getMapList("abilities")) {
            Params params = new Params(raw);
            String type = params.str("type", "").toLowerCase(Locale.ROOT);
            Abilities.Action action = plugin.abilities().find(type);
            if (action == null) {
                plugin.getLogger().warning("totems.yml: " + id + ": unknown ability '" + type + "'. Known: "
                        + plugin.abilities().names());
                continue;
            }
            String effect = params.str("effect", null);
            if (effect != null && Compat.effect(effect) == null) {
                plugin.getLogger().warning("totems.yml: " + id + ": unknown potion effect '" + effect + "'");
                continue;
            }
            abilities.add(new Totem.Ability(type, params, action));
        }
        t.abilities = abilities;
        return t;
    }

    private Totem.Screen screen(Totem t, ConfigurationSection s) {
        ConfigurationSection def = plugin.getConfig().getConfigurationSection("screen-effect");
        Totem.Screen x = new Totem.Screen();
        String mode = def == null ? "off" : def.getString("mode", "off").toLowerCase(Locale.ROOT);
        String glyph = s.getString("screen-effect.glyph", "");
        boolean own = !glyph.isEmpty();
        // A totem with its own glyph works in any mode; the bundled overlay follows the global mode.
        x.enabled = s.getBoolean("screen-effect.enabled", true) && (own || !mode.equals("off"));
        x.glyph = own ? glyph : (def == null ? "" : def.getString("glyph", "\uE7F0"));
        // The bundled core shader recognises the colour (254, 1, number) and never draws it as text.
        String marker = String.format("#FE01%02X", Math.max(1, Math.min(255, t.number)));
        x.color = s.getString("screen-effect.color", !own && mode.equals("shader") ? marker : t.color);
        x.font = s.getString("screen-effect.font", "");
        x.channel = s.getString("screen-effect.channel", "title").toLowerCase(Locale.ROOT);
        x.fadeIn = s.getInt("screen-effect.fade-in", def == null ? 2 : def.getInt("fade-in", 2));
        x.stay = s.getInt("screen-effect.stay", def == null ? 10 : def.getInt("stay", 10));
        x.fadeOut = s.getInt("screen-effect.fade-out", def == null ? 20 : def.getInt("fade-out", 20));
        return x;
    }
}
