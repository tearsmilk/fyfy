package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.util.ItemCodec;
import me.tearsmilk.volcanofy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.TreeSet;

/** Items an admin has saved from his hand, for "item: saved:NAME". In items.yml. */
public final class SavedItems {

    private final VolcanoFyPlugin plugin;
    private YamlConfiguration yaml = new YamlConfiguration();

    public SavedItems(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    synchronized void load() {
        if (new File(plugin.getDataFolder(), "items.yml").exists()) {
            yaml = plugin.read("items.yml");
        }
    }

    public synchronized ItemStack get(String name) {
        String s = yaml.getString("items." + name);
        return s == null ? null : ItemCodec.read(s);
    }

    public synchronized Set<String> names() {
        ConfigurationSection s = yaml.getConfigurationSection("items");
        return s == null ? new TreeSet<>() : new TreeSet<>(s.getKeys(false));
    }

    /** @param item null removes it */
    public synchronized void set(String name, ItemStack item) {
        yaml.set("items." + name, item == null ? null : ItemCodec.write(item));
        String text = yaml.saveToString();
        plugin.io(() -> {
            try {
                SafeFile.writeYaml(new File(plugin.getDataFolder(), "items.yml"), text);
            } catch (IOException e) {
                plugin.trouble("Writing items.yml", e);
            }
        });
    }
}
