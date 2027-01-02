package me.tearsmilk.enchantfy.api;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.book.Books;
import me.tearsmilk.enchantfy.book.Names;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Registry;
import me.tearsmilk.enchantfy.item.Gear;
import org.bukkit.inventory.ItemStack;

/** For the parts of EnchantFy and for other plugins. Only while EnchantFy is enabled, on the main thread. */
public final class EnchantFyApi {

    private EnchantFyApi() {}

    private static EnchantFyPlugin plugin() {
        EnchantFyPlugin p = EnchantFyPlugin.instance();
        if (p == null) {
            throw new IllegalStateException("EnchantFy is not enabled");
        }
        return p;
    }

    public static Registry registry() {
        return plugin().registry();
    }

    public static Books books() {
        return plugin().books();
    }

    public static Gear gear() {
        return plugin().gear();
    }

    public static Names names() {
        return plugin().names();
    }

    /** A new book. @throws IllegalArgumentException for an enchantment or level that is not there */
    public static ItemStack create(String id, int level) {
        return books().create(id, level);
    }

    /** The level of an enchantment of the books on an item, 0 = none: drill, magnet, looting ... */
    public static int level(ItemStack item, String id) {
        return gear().level(item, id);
    }

    /** Puts it on in place, without checks (0 takes it off). */
    public static void setLevel(ItemStack item, String id, int level) {
        EnchantType t = registry().get(id);
        if (t == null) {
            throw new IllegalArgumentException("no enchantment " + id);
        }
        gear().set(item, t, level);
    }
}
