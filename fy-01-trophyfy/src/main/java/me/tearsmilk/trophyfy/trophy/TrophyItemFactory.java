package me.tearsmilk.trophyfy.trophy;

import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Builds and recognises the physical trophy item (tagged via persistent data). */
public final class TrophyItemFactory {

    private final NamespacedKey key;
    private final NamespacedKey idKey;
    private volatile TrophyConfig config;

    public TrophyItemFactory(Plugin plugin, TrophyConfig config) {
        this.key = new NamespacedKey(plugin, "trophy");
        this.idKey = new NamespacedKey(plugin, "id");
        this.config = config;
    }

    public void updateConfig(TrophyConfig config) {
        this.config = config;
    }

    public NamespacedKey key() {
        return key;
    }

    /** True if the stack is a TrophyFy trophy (checked by persistent-data tag). */
    public boolean isTrophy(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || !stack.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }
        Byte flag = meta.getPersistentDataContainer().get(key, PersistentDataType.BYTE);
        return flag != null && flag == (byte) 1;
    }

    /** The id a trophy was created with; empty for other items and trophies of older versions. */
    public String id(ItemStack stack) {
        if (!isTrophy(stack)) {
            return "";
        }
        String id = stack.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        return id == null ? "" : id;
    }

    /** Build a fresh trophy item from the current config. The id also keeps two trophies from stacking. */
    public ItemStack create(String id) {
        Material material = parseMaterial(config.itemMaterial);
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(config.itemName));
            if (config.itemLore != null && !config.itemLore.isEmpty()) {
                List<String> lore = new ArrayList<>();
                for (String line : config.itemLore) {
                    lore.add(Text.color(line));
                }
                meta.setLore(lore);
            }
            if (config.itemCustomModelData > 0) {
                meta.setCustomModelData(config.itemCustomModelData);
            }
            if (config.itemGlow) {
                meta.addEnchant(Enchantment.DURABILITY, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
            }
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static Material parseMaterial(String name) {
        if (name != null) {
            Material m = Material.matchMaterial(name.toUpperCase(Locale.ROOT).trim());
            if (m != null && m.isItem()) {
                return m;
            }
        }
        return Material.NETHER_STAR;
    }
}
