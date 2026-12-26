package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.hook.Hooks;
import me.tearsmilk.meteorfy.util.Colors;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Weighted;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Reads types.yml. A mistake in one type is reported and never breaks the others. */
public final class TypeRegistry {

    private final MeteorFyPlugin plugin;
    private volatile Map<String, MeteorType> types = Collections.emptyMap();
    private String language = "ru_ru";

    public TypeRegistry(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    public MeteorType get(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<MeteorType> all() {
        return types.values();
    }

    /** Rarity by its chance first, then a type of that rarity by weight. */
    public MeteorType random(Random random) {
        Map<Rarity, Weighted<MeteorType>> byRarity = new LinkedHashMap<>();
        for (MeteorType t : types.values()) {
            if (t.weight > 0) {
                byRarity.computeIfAbsent(t.rarity, r -> new Weighted<>()).add(t, t.weight);
            }
        }
        Weighted<Rarity> rarities = new Weighted<>();
        for (Rarity r : byRarity.keySet()) {
            rarities.add(r, plugin.getConfig().getDouble("rarities." + r.key(), 1));
        }
        Rarity rarity = rarities.pick(random);
        return rarity == null ? null : byRarity.get(rarity).pick(random);
    }

    public void load(ConfigurationSection yaml, String language) {
        this.language = language;
        Map<String, MeteorType> out = new LinkedHashMap<>();
        ConfigurationSection all = yaml.getConfigurationSection("types");
        for (String key : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(key);
            String id = key.toLowerCase(Locale.ROOT);
            if (s == null || !s.getBoolean("enabled", true)) {
                continue;
            }
            MeteorType t = read(id, s);
            if (t != null) {
                out.put(id, t);
            }
        }
        types = Collections.unmodifiableMap(out);
    }

    private void warn(String id, String text) {
        plugin.getLogger().warning("types.yml, " + id + ": " + text);
    }

    private MeteorType read(String id, ConfigurationSection s) {
        MeteorType t = new MeteorType(id);
        t.name = text(s, "name", id);
        t.description = lines(s, "description");
        try {
            t.rarity = Rarity.valueOf(s.getString("rarity", "common").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warn(id, "unknown rarity '" + s.getString("rarity") + "', common is used");
        }
        t.weight = s.getDouble("weight", 1);
        t.size = Math.max(1, Math.min(Form.MAX_SIZE, s.getInt("size", 3)));
        for (String shape : s.isString("shapes") ? Collections.singletonList(s.getString("shapes")) : s.getStringList("shapes")) {
            if (Form.SHAPES.contains(shape.toLowerCase(Locale.ROOT))) {
                t.shapes.add(shape.toLowerCase(Locale.ROOT));
            } else if (!shape.equalsIgnoreCase("any")) {
                warn(id, "unknown shape '" + shape + "', there are " + Form.SHAPES);
            }
        }
        t.crumble = Math.max(0, Math.min(8, s.getInt("crumble", 0)));
        t.duration = Math.max(10, s.getInt("duration", 300));
        t.icon = s.getString("icon", "MAGMA_BLOCK");
        t.customModelData = s.getInt("custom-model-data", 0);
        t.itemModel = s.getString("item-model", "");
        t.veins = Math.max(0, Math.min(100, s.getDouble("veins", 0)));
        t.trail = s.getString("trail", "flame");
        t.color = Colors.rgb(s.getString("color", "#FF8C28"));
        blocks(id, s, "shell", t.shell);
        blocks(id, s, "core", t.core);
        blocks(id, s, "crater", t.crater);
        if (t.shell.isEmpty() || t.core.isEmpty()) {
            warn(id, "has no usable shell or core blocks, the type is skipped");
            return null;
        }
        t.shellLoot = loot(id, s.getConfigurationSection("loot.shell"));
        t.coreLoot = loot(id, s.getConfigurationSection("loot.core"));
        t.sold = s.getBoolean("shop.enabled", s.isSet("shop.price"));
        t.price = Math.max(0, s.getDouble("shop.price", 0));
        t.currency = s.getString("shop.currency", "default");
        double back = Form.expectedMoney(t, t.currency);
        if (t.sold && back >= t.price && back > 0) {
            warn(id, "costs " + t.price + " but gives back about " + Math.round(back) + " in money: buying it again and again prints money");
        }
        return t;
    }

    private void blocks(String id, ConfigurationSection s, String path, Weighted<Material> to) {
        ConfigurationSection list = s.getConfigurationSection(path);
        if (list == null) {
            return;
        }
        for (String name : list.getKeys(false)) {
            Material m = Compat.material(name);
            if (m == null || !m.isBlock() || !m.isSolid()) {
                warn(id, path + ": '" + name + "' is not a solid block of this version");
            } else if (m.hasGravity() || m.isItem() && new ItemStack(m).getItemMeta() instanceof BlockStateMeta) {
                warn(id, path + ": '" + name + "' falls or stores data and cannot be a part of a meteorite");
            } else {
                to.add(m, list.getDouble(name, 1));
            }
        }
    }

    private Loot loot(String id, ConfigurationSection s) {
        Loot loot = new Loot();
        if (s == null) {
            return loot;
        }
        double[] rolls = range(s.getString("rolls", "1"), 1);
        loot.rollsMin = (int) rolls[0];
        loot.rollsMax = (int) rolls[1];
        loot.chance = Math.max(0, Math.min(100, s.getDouble("chance", 100)));
        for (Map<?, ?> raw : s.getMapList("items")) {
            ConfigurationSection e = new MemoryConfiguration().createSection("entry", raw);
            Loot.Entry entry = new Loot.Entry();
            entry.item = e.getString("item", "");
            Material material = Compat.material(entry.item);
            if (!entry.item.isEmpty() && !Hooks.isCustomRef(entry.item) && (material == null || !material.isItem())) {
                warn(id, "loot: unknown item '" + entry.item + "'");
                continue;
            }
            double[] amount = range(e.getString("amount", "1"), 1);
            entry.min = (int) Math.max(1, Math.min(64, amount[0]));
            entry.max = (int) Math.max(entry.min, Math.min(64, amount[1]));
            entry.chance = e.getDouble("chance", 100);
            entry.name = text(e, "name", "");
            entry.lore = lines(e, "lore");
            ConfigurationSection enchants = e.getConfigurationSection("enchants");
            if (enchants != null) {
                for (String name : enchants.getKeys(false)) {
                    if (Loot.enchantment(name) == null) {
                        warn(id, "loot: unknown enchantment '" + name + "'");
                    } else {
                        entry.enchants.put(name, enchants.getInt(name));
                    }
                }
            }
            entry.customModelData = e.getInt("custom-model-data", 0);
            entry.itemModel = e.getString("item-model", "");
            double[] money = range(e.getString("money", "0"), 0);
            entry.moneyMin = money[0];
            entry.moneyMax = money[1];
            entry.currency = e.getString("currency", "default");
            entry.commands = e.isString("command") ? Collections.singletonList(e.getString("command")) : e.getStringList("commands");
            entry.message = text(e, "message", "");
            entry.broadcast = e.getBoolean("broadcast", false);
            if (entry.item.isEmpty() && entry.commands.isEmpty() && entry.moneyMax <= 0) {
                warn(id, "loot: an entry without item, money and command is skipped");
                continue;
            }
            loot.entries.add(entry, e.getDouble("weight", 1));
        }
        return loot;
    }

    /** "3" or "1-3"; the result is ordered and not negative. */
    static double[] range(String text, double def) {
        try {
            String[] parts = text.trim().split("\\s*-\\s*", 2);
            double a = Double.parseDouble(parts[0]);
            double b = parts.length > 1 ? Double.parseDouble(parts[1]) : a;
            return new double[] {Math.max(0, Math.min(a, b)), Math.max(0, Math.max(a, b))};
        } catch (NumberFormatException e) {
            return new double[] {def, def};
        }
    }

    /** A plain string, or a section with a string per language. */
    private String text(ConfigurationSection s, String path, String def) {
        ConfigurationSection languages = s.getConfigurationSection(path);
        if (languages == null) {
            return s.getString(path, def);
        }
        String first = languages.getKeys(false).stream().findFirst().map(languages::getString).orElse(def);
        return languages.getString(language, first);
    }

    private List<String> lines(ConfigurationSection s, String path) {
        ConfigurationSection languages = s.getConfigurationSection(path);
        if (languages == null) {
            return s.isString(path) ? new ArrayList<>(Collections.singletonList(s.getString(path))) : s.getStringList(path);
        }
        for (String key : new String[] {language, languages.getKeys(false).stream().findFirst().orElse(language)}) {
            if (languages.isSet(key)) {
                return languages.isString(key) ? new ArrayList<>(Collections.singletonList(languages.getString(key))) : languages.getStringList(key);
            }
        }
        return new ArrayList<>();
    }
}
