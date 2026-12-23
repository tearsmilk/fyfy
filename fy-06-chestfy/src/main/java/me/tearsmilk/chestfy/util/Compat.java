package me.tearsmilk.chestfy.util;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.Locale;

/** Names and methods that changed between 1.16.5 and current versions. */
public final class Compat {

    private static Method setItemModel;

    static {
        try {
            setItemModel = ItemMeta.class.getMethod("setItemModel", NamespacedKey.class);
        } catch (NoSuchMethodException ignored) {
            // before 1.21.2 there is no item_model component
        }
    }

    private Compat() {}

    /** Sounds are addressed by key ("block.ender_chest.open"), which never changed, unlike the enum. */
    public static void sound(Player player, String key, float volume, float pitch) {
        if (key != null && !key.isEmpty()) {
            try {
                player.playSound(player.getLocation(), key.toLowerCase(Locale.ROOT), volume, pitch);
            } catch (RuntimeException e) {
                // A key with a wrong character ("block.chest.open,"): silence, but whatever comes next must still happen.
            }
        }
    }

    public static void itemModel(ItemMeta meta, String key) {
        String[] parts = key.toLowerCase(Locale.ROOT).split(":", 2);
        if (setItemModel == null || parts.length != 2) {
            return;
        }
        try {
            setItemModel.invoke(meta, new NamespacedKey(parts[0], parts[1]));
        } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
            // bad key: keep the base item look
        }
    }
}
