package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.util.ItemCodec;
import me.tearsmilk.eventyfy.util.OwnedYaml;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.Set;
import java.util.TreeSet;

/** Items an admin has saved from his hand, for "item: saved:NAME". In items.yml. */
public final class SavedItems {

    private final OwnedYaml file;

    SavedItems(OwnedYaml file) {
        this.file = file;
    }

    void load() {
        file.load();
    }

    public ItemStack get(String name) {
        String s = file.get(yaml -> yaml.getString("items." + name));
        return s == null ? null : ItemCodec.read(s);
    }

    public Set<String> names() {
        return file.get(yaml -> {
            ConfigurationSection s = yaml.getConfigurationSection("items");
            return s == null ? new TreeSet<>() : new TreeSet<>(s.getKeys(false));
        });
    }

    /** @param item null removes it */
    public void set(String name, ItemStack item) {
        put(name, item == null ? null : ItemCodec.write(item));
    }

    /** Write what could not be written before. */
    void flush() {
        file.flush();
    }

    void put(String name, String text) {
        file.change(yaml -> {
            Object items = yaml.get("items");
            if (items != null && !(items instanceof ConfigurationSection)) {
                yaml.set("not-read", items); // no list of items, but the owner wrote it
                yaml.set("items", null);
            }
            yaml.set("items." + name, text);
            return true;
        });
    }
}
