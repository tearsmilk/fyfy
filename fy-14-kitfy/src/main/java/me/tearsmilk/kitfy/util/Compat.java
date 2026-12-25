package me.tearsmilk.kitfy.util;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.Locale;

/** Methods that do not exist in 1.16.5. */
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

    /** What newer versions show below the lore: the contents of a bundle, the effects of a potion. */
    public static void hideMore(ItemMeta meta) {
        for (String name : new String[] {"HIDE_ADDITIONAL_TOOLTIP", "HIDE_POTION_EFFECTS"}) {
            try {
                meta.addItemFlags(ItemFlag.valueOf(name));
            } catch (IllegalArgumentException e) {
                // this version calls it something else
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
