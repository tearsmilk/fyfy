package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.Locale;

/** What an item is called in a line of text. A server knows only ids, so the names are in the texts under "items". */
public final class Names {

    private static Method hasItemName;
    private static Method getItemName;

    static {
        try {
            hasItemName = ItemMeta.class.getMethod("hasItemName");
            getItemName = ItemMeta.class.getMethod("getItemName");
        } catch (NoSuchMethodException ignored) {
            // before 1.20.5 there is only the display name
        }
    }

    private Names() {}

    public static String of(VolcanoFyPlugin plugin, ItemStack item) {
        ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
        if (meta != null && meta.hasDisplayName()) {
            return meta.getDisplayName();
        }
        if (meta != null && hasItemName != null) {
            try {
                if ((Boolean) hasItemName.invoke(meta)) {
                    return (String) getItemName.invoke(meta);
                }
            } catch (ReflectiveOperationException ignored) {
                // the id is enough
            }
        }
        return plugin.messages().raw("items." + item.getType().name(), words(item.getType().name()));
    }

    /** IRON_INGOT as "Iron ingot". */
    static String words(String id) {
        String s = id.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
