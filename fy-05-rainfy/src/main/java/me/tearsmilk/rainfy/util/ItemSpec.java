package me.tearsmilk.rainfy.util;

import me.tearsmilk.rainfy.hook.Hooks;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * An item described in a config:
 * <pre>
 * item: GOLD_NUGGET        # or nexo:id, oraxen:id, itemsadder:namespace:id
 * amount: 1-3
 * name: "&6Монета"
 * lore: ["..."]
 * glint: true
 * custom-model-data: 1
 * item-model: "pack:coin"   # 1.21.2+
 * enchants: ["sharpness 3"]
 * </pre>
 * A short form is just the item as a string.
 */
public final class ItemSpec {

    public final String item;
    public final String amount;
    public final String name;
    public final List<String> lore;
    public final boolean glint;
    public final int customModelData;
    public final String itemModel;
    public final List<String> enchants;

    public ItemSpec(Conf c, String def) {
        this.item = c.str("item", def);
        this.amount = c.str("amount", "1");
        this.name = c.str("name", "");
        this.lore = c.strings("lore");
        this.glint = c.bool("glint", false);
        this.customModelData = c.integer("custom-model-data", 0);
        this.itemModel = c.str("item-model", "");
        this.enchants = c.strings("enchants");
    }

    /** From a value that is either a string or a map. */
    public static ItemSpec of(Object node, String def) {
        return new ItemSpec(Conf.from(node), node instanceof String ? (String) node : def);
    }

    /** @return whether the item exists in this version (custom items are only known later, so they count as valid) */
    public boolean valid() {
        return Hooks.isCustomRef(item) || material(item) != null;
    }

    public static Material material(String name) {
        Material m = name == null ? null : Material.matchMaterial(name);
        return m == null || m == Material.AIR || !m.isItem() ? null : m;
    }

    /** @param texts fills placeholders in the name and lore before colours are applied, may be null */
    public ItemStack create(UnaryOperator<String> texts) {
        ItemStack stack = Hooks.isCustomRef(item) ? Hooks.item(item) : null;
        boolean custom = stack != null;
        if (stack == null) {
            Material m = material(item);
            stack = new ItemStack(m == null ? Material.PAPER : m);
        }
        stack.setAmount(Math.max(1, Math.min(stack.getMaxStackSize(), (int) Ranges.roll(amount, 1))));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        if (!custom) {
            if (customModelData > 0) {
                meta.setCustomModelData(customModelData);
            }
            if (!itemModel.isEmpty()) {
                Compat.itemModel(meta, itemModel);
            }
        }
        if (!name.isEmpty()) {
            meta.setDisplayName(text(name, texts));
        }
        if (!lore.isEmpty()) {
            List<String> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(text(line, texts));
            }
            meta.setLore(lines);
        }
        for (String e : enchants) {
            String[] parts = e.trim().split("[ :]+");
            Enchantment type = enchantment(parts[0]);
            if (type != null) {
                meta.addEnchant(type, parts.length > 1 ? (int) Ranges.roll(parts[1], 1) : 1, true);
            }
        }
        if (glint && enchants.isEmpty()) {
            Enchantment unbreaking = enchantment("unbreaking");
            if (unbreaking != null) {
                meta.addEnchant(unbreaking, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private static Enchantment enchantment(String key) {
        try {
            return Enchantment.getByKey(NamespacedKey.minecraft(key.toLowerCase(java.util.Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String text(String raw, UnaryOperator<String> texts) {
        return Colors.parse(Hooks.glyphs(texts == null ? raw : texts.apply(raw)));
    }
}
