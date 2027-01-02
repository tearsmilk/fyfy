package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.brand.Brand;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Where a cart, a boat or falling sand came from; written on the entity itself, so it survives a restart. */
final class Origin {

    private Origin() {}

    private static NamespacedKey key(Plugin plugin) {
        return Brand.key("from");
    }

    static void set(Plugin plugin, Entity e, int x, int y, int z) {
        e.getPersistentDataContainer().set(key(plugin), PersistentDataType.INTEGER_ARRAY, new int[] {x, y, z});
    }

    static Location of(Plugin plugin, Entity e) {
        int[] a = e.getPersistentDataContainer().get(key(plugin), PersistentDataType.INTEGER_ARRAY);
        return a == null || a.length != 3 ? null : new Location(e.getWorld(), a[0], a[1], a[2]);
    }
}
