package me.tearsmilk.eventyfy.util;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** A mark on a chunk, a player or an item. Those left by VolcanoFy, as the plugin was called before, count as well. */
public final class Mark {

    private final NamespacedKey key;
    private final NamespacedKey old;

    @SuppressWarnings("deprecation") // the plugin of this name is not here any more, its marks are
    public Mark(Plugin plugin, String name) {
        key = new NamespacedKey(plugin, name);
        old = new NamespacedKey("volcanofy", name);
    }

    public <T, Z> boolean has(PersistentDataContainer data, PersistentDataType<T, Z> type) {
        return data.has(key, type) || data.has(old, type);
    }

    /** Null when there is none. */
    public <T, Z> Z get(PersistentDataContainer data, PersistentDataType<T, Z> type) {
        Z z = data.get(key, type);
        return z != null ? z : data.get(old, type);
    }

    /** Whether only VolcanoFy has marked it. */
    public <T, Z> boolean old(PersistentDataContainer data, PersistentDataType<T, Z> type) {
        return !data.has(key, type) && data.has(old, type);
    }

    public <T, Z> void set(PersistentDataContainer data, PersistentDataType<T, Z> type, Z value) {
        data.set(key, type, value);
        data.remove(old);
    }

    public void remove(PersistentDataContainer data) {
        data.remove(key);
        data.remove(old);
    }
}
