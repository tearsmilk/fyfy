package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** saved.yml: items an admin has shown to the buyer, with everything on them. */
public final class SavedItems {

    private final File file;
    private final OwnerFiles files;
    private final Map<String, String> lines = new ConcurrentHashMap<>();
    private final Map<String, ItemStack> items = new ConcurrentHashMap<>();

    public SavedItems(File file, OwnerFiles files) {
        this.file = file;
        this.files = files;
    }

    public synchronized void load() {
        YamlConfiguration y = file.exists() ? files.load(file) : new YamlConfiguration();
        if (y == null) {
            return; // the console says why; the ones from before stay
        }
        lines.clear();
        items.clear();
        for (String key : y.getKeys(false)) {
            lines.put(key, String.valueOf(y.get(key)));
            ItemStack item = ItemCodec.read(lines.get(key));
            if (item != null) {
                items.put(key, item);
            }
        }
    }

    /** One piece of it, or null. */
    public ItemStack get(String key) {
        ItemStack item = items.get(key);
        return item == null ? null : item.clone();
    }

    public synchronized void put(String key, ItemStack item) {
        ItemStack one = item.clone();
        one.setAmount(1);
        items.put(key, one);
        lines.put(key, ItemCodec.write(one));
        save();
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        lines.forEach(y::set);
        files.save(file, y);
    }
}
