package me.tearsmilk.skillsfy.item;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.hook.Hooks;
import me.tearsmilk.skillsfy.util.Compat;
import me.tearsmilk.skillsfy.util.ItemCodec;
import me.tearsmilk.skillsfy.util.Items;
import me.tearsmilk.skillsfy.util.Problems;
import me.tearsmilk.skillsfy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Items an admin saved from his hand with everything on them, items.yml. */
public final class SavedItems {

    private final SkillsFyPlugin plugin;
    private volatile Map<String, String> items = new TreeMap<>();
    private volatile boolean broken;

    public SavedItems(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "items.yml");
    }

    public void reload(Problems problems) {
        Map<String, String> next = new TreeMap<>();
        YamlConfiguration y = new YamlConfiguration();
        broken = false;
        try {
            if (file().exists()) {
                y.load(file());
            }
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            problems.add("items.yml", String.valueOf(e.getMessage()));
        }
        ConfigurationSection all = y.getConfigurationSection("items");
        if (all != null) {
            for (String name : all.getKeys(false)) {
                String text = all.getString(name);
                next.put(name.toLowerCase(Locale.ROOT), text);
                if (ItemCodec.read(String.valueOf(text)) == null) {
                    problems.add("items.yml: " + name, "this server cannot read the item");
                }
            }
        }
        items = next;
    }

    public List<String> names() {
        return new ArrayList<>(items.keySet());
    }

    /** @param item null = delete. @return whether it was done */
    public synchronized boolean put(String name, ItemStack item) {
        if (broken || item == null && !items.containsKey(name)) {
            return false;
        }
        Map<String, String> next = new TreeMap<>(items);
        if (item == null) {
            next.remove(name);
        } else {
            next.put(name, ItemCodec.write(item));
        }
        YamlConfiguration y = new YamlConfiguration();
        next.forEach((k, v) -> y.set("items." + k, v));
        try {
            SafeFile.write(file(), y.saveToString());
        } catch (IOException e) {
            plugin.trouble("items.yml", e);
            return false;
        }
        items = next;
        return true;
    }

    /**
     * A line of rewards.yml or shop.yml: "DIAMOND 3", "saved:pickaxe", "nexo:ruby 2", "scroll:mining:500", "booster:mining:2:1h",
     * "global-booster:*:1.5:30m", "points:5".
     * @return the text for a claim. @throws IllegalArgumentException with the reason
     */
    public static final class Line {
        /** Without the number. */
        public final String what;
        public final int amount;

        public Line(String text) {
            String[] w = text.trim().split("\\s+");
            boolean number = w.length > 1 && w[w.length - 1].matches("\\d{1,4}");
            amount = number ? Integer.parseInt(w[w.length - 1]) : 1;
            what = String.join(" ", number ? java.util.Arrays.copyOf(w, w.length - 1) : w);
            if (amount < 1) {
                throw new IllegalArgumentException("\"" + text + "\": the number must be greater than 0");
            }
        }
    }

    /** null when there is no such item now. Its number may be more than a stack. */
    public ItemStack make(Line line, SkillItems own) {
        String low = line.what.toLowerCase(Locale.ROOT);
        ItemStack item;
        if (low.startsWith("saved:")) {
            String text = items.get(low.substring(6));
            item = text == null ? null : ItemCodec.read(text);
            if (item != null) {
                item.setAmount(item.getAmount() * line.amount);
            }
            return item;
        }
        item = SkillItems.isOwn(low) ? own.item(low) : Items.parse(line.what);
        if (item != null) {
            item.setAmount(line.amount);
        }
        return item;
    }

    /** @throws IllegalArgumentException when it can never be an item */
    public void check(String text, SkillItems own) {
        Line line = new Line(text);
        String low = line.what.toLowerCase(Locale.ROOT);
        if (SkillItems.isOwn(low)) {
            own.item(low);
        } else if (low.startsWith("saved:") ? !items.containsKey(low.substring(6)) : !Hooks.isCustomRef(low) && Compat.material(line.what.split("\\s")[0]) == null) {
            throw new IllegalArgumentException("there is no item \"" + line.what + "\"");
        }
    }
}
