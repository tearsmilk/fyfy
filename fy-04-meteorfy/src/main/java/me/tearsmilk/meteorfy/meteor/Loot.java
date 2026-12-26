package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.hook.Hooks;
import me.tearsmilk.meteorfy.util.Colors;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Weighted;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** What one block gives: a number of rolls over a weighted list. */
public final class Loot {

    public static final class Entry {
        public String item = "";
        public int min = 1;
        public int max = 1;
        public double chance = 100;
        public String name = "";
        public List<String> lore = new ArrayList<>();
        public Map<String, Integer> enchants = new LinkedHashMap<>();
        public int customModelData;
        public String itemModel = "";
        public double moneyMin;
        public double moneyMax;
        public String currency = "default";
        public List<String> commands = new ArrayList<>();
        public String message = "";
        public boolean broadcast;

        /** @return the item, or null when the entry has none or the custom item does not exist */
        public ItemStack create(Random random) {
            if (item.isEmpty()) {
                return null;
            }
            boolean custom = Hooks.isCustomRef(item);
            Material material = custom ? null : Compat.material(item);
            ItemStack stack = custom ? Hooks.item(item) : material == null || !material.isItem() ? null : new ItemStack(material);
            if (stack == null) {
                return null;
            }
            stack.setAmount(min + random.nextInt(max - min + 1));
            ItemMeta meta = stack.getItemMeta();
            if (meta == null) {
                return stack;
            }
            if (!name.isEmpty()) {
                meta.setDisplayName(Colors.parse(Hooks.glyphs(name)));
            }
            if (!lore.isEmpty()) {
                List<String> out = new ArrayList<>();
                for (String line : lore) {
                    out.add(Colors.parse(Hooks.glyphs(line)));
                }
                meta.setLore(out);
            }
            for (Map.Entry<String, Integer> e : enchants.entrySet()) {
                Enchantment enchantment = enchantment(e.getKey());
                if (enchantment != null) {
                    if (meta instanceof EnchantmentStorageMeta) { // a book keeps them for the anvil
                        ((EnchantmentStorageMeta) meta).addStoredEnchant(enchantment, e.getValue(), true);
                    } else {
                        meta.addEnchant(enchantment, e.getValue(), true);
                    }
                }
            }
            if (customModelData > 0) {
                meta.setCustomModelData(customModelData);
            }
            if (!itemModel.isEmpty()) {
                Compat.itemModel(meta, itemModel);
            }
            stack.setItemMeta(meta);
            return stack;
        }
    }

    /** @return the enchantment by its key like "fire_aspect", or null */
    static Enchantment enchantment(String key) {
        try {
            return Enchantment.getByKey(NamespacedKey.minecraft(key.toLowerCase(Locale.ROOT).replace("minecraft:", "")));
        } catch (IllegalArgumentException e) {
            return null; // not a valid key at all
        }
    }

    /** Average money in this currency from one block. */
    public double expectedMoney(String currency) {
        double sum = 0;
        for (Entry e : entries.items()) {
            if (e.currency.equalsIgnoreCase(currency)) {
                sum += entries.share(e) * Math.min(100, e.chance) / 100 * (e.moneyMin + e.moneyMax) / 2;
            }
        }
        return sum * (rollsMin + rollsMax) / 2 * chance / 100;
    }

    /** Percent of blocks that give anything. */
    public double chance = 100;
    public int rollsMin = 1;
    public int rollsMax = 1;
    public final Weighted<Entry> entries = new Weighted<>();

    public List<Entry> roll(Random random) {
        List<Entry> out = new ArrayList<>();
        if (random.nextDouble() * 100 >= chance) {
            return out;
        }
        int rolls = rollsMin + random.nextInt(rollsMax - rollsMin + 1);
        for (int i = 0; i < rolls && !entries.isEmpty(); i++) {
            Entry e = entries.pick(random);
            if (random.nextDouble() * 100 < e.chance) {
                out.add(e);
            }
        }
        return out;
    }
}
