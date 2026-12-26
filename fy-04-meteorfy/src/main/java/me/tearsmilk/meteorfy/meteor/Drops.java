package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.util.ItemCodec;
import me.tearsmilk.meteorfy.util.SafeFile;
import org.bukkit.configuration.InvalidConfigurationException;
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
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Items an admin put into the loot in the game, with all their data. Kept in drops.yml.
 * Every mined block rolls each of them on its own.
 */
public final class Drops {

    /** Stands for every type. */
    public static final String ALL = "all";
    public static final double[] CHANCES = {0.01, 0.05, 0.1, 0.25, 0.5, 1, 2, 3, 5, 7, 10, 15, 20, 25, 30, 40, 50, 75, 100};

    public enum Where { ANY, CORE, SHELL }

    /** One item; never changes, an edit makes a new one. */
    public static final class Drop {
        private final ItemStack item;
        private final String data;
        public final double chance;
        public final Where where;
        public final boolean announce;

        private Drop(ItemStack item, String data, double chance, Where where, boolean announce) {
            this.item = item;
            this.data = data;
            this.chance = chance;
            this.where = where;
            this.announce = announce;
        }

        /** @return a fresh copy, or null when this server cannot read the item */
        public ItemStack item() {
            return item == null ? null : item.clone();
        }

        public Drop chance(double value) {
            return new Drop(item, data, value, where, announce);
        }

        public Drop where(Where value) {
            return new Drop(item, data, chance, value, announce);
        }

        public Drop announce(boolean value) {
            return new Drop(item, data, chance, where, value);
        }
    }

    private final File file;
    private final Logger log;
    private Map<String, List<Drop>> drops = new LinkedHashMap<>();
    private Set<String> replaced = new TreeSet<>();
    /** The file on the disk could not be read: it is kept aside before anything is written over it. */
    private boolean damaged;

    public Drops(File folder, Logger log) {
        this.file = new File(folder, "drops.yml");
        this.log = log;
    }

    public synchronized void load() {
        drops = new LinkedHashMap<>();
        replaced = new TreeSet<>();
        damaged = false;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            damaged = true;
            log.severe("drops.yml has an error, own drops are off until it is fixed: " + e.getMessage());
            return;
        }
        replaced.addAll(yaml.getStringList("replace-default-loot"));
        for (String type : yaml.getConfigurationSection("drops") == null ? Collections.<String>emptySet() : yaml.getConfigurationSection("drops").getKeys(false)) {
            List<Drop> list = new ArrayList<>();
            for (Map<?, ?> m : yaml.getMapList("drops." + type)) {
                String data = String.valueOf(m.get("item"));
                ItemStack item = ItemCodec.read(data);
                if (item == null) {
                    log.warning("drops.yml, " + type + ": this server cannot read the item '" + m.get("about") + "', it is kept in the file but does not drop");
                }
                Where where = Where.ANY;
                try {
                    where = Where.valueOf(String.valueOf(m.get("from")).toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    // anywhere
                }
                Object chance = m.get("chance");
                list.add(new Drop(item, data, chance instanceof Number ? ((Number) chance).doubleValue() : 5, where, Boolean.TRUE.equals(m.get("announce"))));
            }
            drops.put(type, list);
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("Own drops of the meteorites. Edit them in the game: /meteor drops");
        yaml.set("replace-default-loot", new ArrayList<>(replaced));
        for (Map.Entry<String, List<Drop>> e : drops.entrySet()) {
            List<Map<String, Object>> list = new ArrayList<>();
            for (Drop d : e.getValue()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("about", d.item == null ? "?" : d.item.getAmount() + " " + d.item.getType().name());
                m.put("chance", d.chance);
                m.put("from", d.where.name().toLowerCase(Locale.ROOT));
                m.put("announce", d.announce);
                m.put("item", d.data);
                list.add(m);
            }
            if (!list.isEmpty()) {
                yaml.set("drops." + e.getKey(), list);
            }
        }
        try {
            if (damaged) {
                java.nio.file.Files.copy(file.toPath(), new File(file.getPath() + ".broken").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                damaged = false;
            }
            SafeFile.write(file, yaml.saveToString());
        } catch (IOException e) {
            log.log(Level.SEVERE, "Could not save drops.yml, the change is lost at the next restart", e);
        }
    }

    public synchronized List<Drop> list(String type) {
        return new ArrayList<>(drops.getOrDefault(type, Collections.emptyList()));
    }

    public synchronized void add(String type, ItemStack item) {
        ItemStack copy = item.clone();
        drops.computeIfAbsent(type, k -> new ArrayList<>()).add(new Drop(copy, ItemCodec.write(copy), 5, Where.ANY, false));
        save();
    }

    /** @param now the new version, or null to remove; nothing happens when somebody else has changed it meanwhile */
    public synchronized void change(String type, Drop was, Drop now) {
        List<Drop> list = drops.getOrDefault(type, new ArrayList<>());
        int i = list.indexOf(was);
        if (i < 0) {
            return;
        }
        if (now == null) {
            list.remove(i);
        } else {
            list.set(i, now);
        }
        save();
    }

    /** Whether the loot of types.yml is switched off for this type. */
    public synchronized boolean replaces(String type) {
        return replaced.contains(type) || replaced.contains(ALL);
    }

    public synchronized boolean replacesItself(String type) {
        return replaced.contains(type);
    }

    public synchronized void toggle(String type) {
        if (!replaced.remove(type)) {
            replaced.add(type);
        }
        save();
    }

    /** What one mined block gives. */
    public synchronized List<Drop> roll(String type, boolean core, Random random) {
        List<Drop> out = new ArrayList<>();
        for (String key : new String[] {type, ALL}) {
            for (Drop d : drops.getOrDefault(key, Collections.emptyList())) {
                if (d.item != null && (d.where == Where.ANY || d.where == Where.CORE == core) && random.nextDouble() * 100 < d.chance) {
                    out.add(d);
                }
            }
        }
        return out;
    }

    /** The next step of the ladder, up or down. */
    public static double step(double chance, boolean up) {
        if (up) {
            for (double c : CHANCES) {
                if (c > chance + 1e-9) {
                    return c;
                }
            }
            return CHANCES[CHANCES.length - 1];
        }
        for (int i = CHANCES.length - 1; i >= 0; i--) {
            if (CHANCES[i] < chance - 1e-9) {
                return CHANCES[i];
            }
        }
        return CHANCES[0];
    }

    public static String percent(double chance) {
        return new java.math.BigDecimal(chance).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /** The given name of the item, or its material in words. */
    public static String name(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        String s = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
