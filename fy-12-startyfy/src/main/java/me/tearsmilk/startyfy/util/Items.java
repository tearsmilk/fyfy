package me.tearsmilk.startyfy.util;

import me.tearsmilk.startyfy.hook.Hooks;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import java.util.Locale;

/**
 * One item written as a line: "NETHERITE_AXE|DIAMOND_AXE glow", "LEATHER_BOOTS #3355FF",
 * "PAPER cmd=1001", "PAPER model=pack:helmet", "nexo:id", "oraxen:id", "itemsadder:pack:id".
 */
public final class Items {

    private Items() {}

    /** Into the inventory, what does not fit at the feet. On the thread of the player. */
    public static void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
    }

    /** A fresh item, or null when the server does not know it (a custom item may appear later, when its plugin has loaded). */
    public static ItemStack parse(String line) {
        String[] words = line == null ? new String[0] : line.trim().split("\\s+");
        if (words.length == 0 || words[0].isEmpty()) {
            return null;
        }
        ItemStack item;
        if (Hooks.isCustomRef(words[0])) {
            item = Hooks.item(words[0]);
        } else {
            Material m = Compat.material(words[0]);
            item = m == null || !m.isItem() || m.isAir() ? null : new ItemStack(m);
        }
        if (item == null || words.length == 1) {
            return item;
        }
        ItemMeta meta = item.getItemMeta();
        for (int i = 1; i < words.length; i++) {
            String w = words[i];
            String low = w.toLowerCase(Locale.ROOT);
            if (low.equals("glow")) {
                meta.addEnchant(Enchantment.LURE, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            } else if (w.matches("#[0-9a-fA-F]{6}") && meta instanceof LeatherArmorMeta) {
                ((LeatherArmorMeta) meta).setColor(Color.fromRGB(Integer.parseInt(w.substring(1), 16)));
            } else if (low.matches("cmd=\\d{1,9}")) {
                meta.setCustomModelData(Integer.parseInt(low.substring(4)));
            } else if (low.startsWith("texture=") && meta instanceof org.bukkit.inventory.meta.SkullMeta) { // PLAYER_HEAD texture=eyJ0ZXh0...
                Heads.texture((org.bukkit.inventory.meta.SkullMeta) meta, w.substring(8));
            } else if (low.startsWith("model=")) {
                Compat.itemModel(meta, w.substring(6));
            }
        }
        item.setItemMeta(meta);
        return item;
    }
}
