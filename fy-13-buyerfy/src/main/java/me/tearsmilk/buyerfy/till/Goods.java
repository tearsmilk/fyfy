package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.hook.Pebbles;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.Locale;

/** Names of goods: a material like WHEAT, or an arrow with its potion like TIPPED_ARROW-SLOWNESS. */
public final class Goods {

    private Goods() {}

    /** WHEAT, TIPPED_ARROW. */
    public static String material(String key) {
        int at = key.indexOf('-');
        return at < 0 ? key : key.substring(0, at);
    }

    /** As the game makes it. Null when this version of the game has no such item. */
    public static ItemStack item(String key) {
        int at = key.indexOf('-');
        Material m = Material.getMaterial(material(key));
        if (m == null || !m.isItem()) {
            return null;
        }
        ItemStack item = new ItemStack(m);
        if (at >= 0) {
            ItemMeta meta = item.getItemMeta();
            if (!(meta instanceof PotionMeta)) {
                return null;
            }
            try { // new servers have this method, old ones another one that is gone now
                PotionMeta.class.getMethod("setBasePotionType", PotionType.class).invoke(meta, PotionType.valueOf(key.substring(at + 1)));
            } catch (ReflectiveOperationException | IllegalArgumentException e) {
                return null;
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Everything about them is as the game made it: no name, no enchantment, no data of a plugin. */
    static boolean is(ItemStack item, String key) {
        if (item == null || Pebbles.is(item)) {
            return false;
        }
        String material = material(key);
        return item.getType().name().equals(material) && (material.equals(key) ? !item.hasItemMeta() : item.isSimilar(item(key)));
    }

    /** How many he carries in his 36 slots. */
    public static int count(Player p, String key) {
        int n = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            n += is(item, key) ? item.getAmount() : 0;
        }
        return n;
    }

    /** For people, when no file has a name for it: Glow berries. */
    public static String name(String key) {
        String id = key.toLowerCase(Locale.ROOT).replace('_', ' ').replace("-", ": ");
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }
}
