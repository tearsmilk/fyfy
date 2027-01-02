package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.hook.Hooks;
import me.tearsmilk.totemsfy.util.Colors;
import me.tearsmilk.totemsfy.util.Compat;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Creates totem items and reads the type and charges stored in them. */
public final class TotemItems {

    private final TotemsFyPlugin plugin;
    private final NamespacedKey idKey;
    private final NamespacedKey chargesKey;
    private final NamespacedKey uniqueKey;

    public TotemItems(TotemsFyPlugin plugin) {
        this.plugin = plugin;
        this.idKey = new NamespacedKey(plugin, "id");
        this.chargesKey = new NamespacedKey(plugin, "charges");
        this.uniqueKey = new NamespacedKey(plugin, "unique");
    }

    public Totem read(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || !stack.hasItemMeta()) {
            return null;
        }
        String id = stack.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        return id == null ? null : plugin.totems().get(id);
    }

    public int charges(ItemStack stack) {
        Integer n = stack.getItemMeta().getPersistentDataContainer().get(chargesKey, PersistentDataType.INTEGER);
        return n == null ? 1 : n;
    }

    public ItemStack create(Totem totem) {
        ItemStack item = Hooks.isCustomRef(totem.item) ? Hooks.item(totem.item) : null;
        boolean custom = item != null;
        if (item == null) {
            Material material = Material.matchMaterial(totem.item);
            item = new ItemStack(material == null || !material.isItem() || material == Material.AIR
                    ? Material.TOTEM_OF_UNDYING : material);
        }
        item.setAmount(1);
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(idKey, PersistentDataType.STRING, totem.id);
        data.set(uniqueKey, PersistentDataType.STRING, UUID.randomUUID().toString()); // never stacks
        if (!custom) { // a Nexo/Oraxen/ItemsAdder item keeps its own model
            if (totem.customModelData > 0) {
                meta.setCustomModelData(totem.customModelData);
            }
            if (!totem.itemModel.isEmpty()) {
                Compat.itemModel(meta, totem.itemModel);
            }
        }
        if (totem.glint) {
            Enchantment unbreaking = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
            if (unbreaking != null) {
                meta.addEnchant(unbreaking, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        }
        describe(meta, totem, totem.charges);
        item.setItemMeta(meta);
        return item;
    }

    /** A copy with another number of charges and a refreshed description. */
    public ItemStack withCharges(ItemStack stack, Totem totem, int charges) {
        ItemStack copy = stack.clone();
        copy.setAmount(1);
        ItemMeta meta = copy.getItemMeta();
        describe(meta, totem, charges);
        copy.setItemMeta(meta);
        return copy;
    }

    private void describe(ItemMeta meta, Totem totem, int charges) {
        meta.getPersistentDataContainer().set(chargesKey, PersistentDataType.INTEGER, charges);
        meta.setDisplayName(text(totem.name));
        meta.setLore(lore(totem, charges));
    }

    public String displayName(Totem totem) {
        return text(totem.name);
    }

    private static String text(String raw) {
        return Colors.parse(Hooks.glyphs(raw));
    }

    private List<String> lore(Totem totem, int charges) {
        StringBuilder bar = new StringBuilder();
        int max = Math.max(charges, totem.charges);
        if (max <= 10) {
            for (int i = 0; i < max; i++) {
                bar.append(i < charges ? plugin.messages().plain("item.charge-full") : plugin.messages().plain("item.charge-empty"));
            }
        }
        List<String> out = new ArrayList<>();
        for (String line : plugin.messages().rawList("item.lore")) {
            if (line.contains("{description}")) {
                for (String d : totem.description) {
                    out.add(text(line.replace("{description}", d)));
                }
            } else {
                out.add(text(line.replace("{bar}", bar).replace("{charges}", String.valueOf(charges))
                        .replace("{max}", String.valueOf(totem.charges))));
            }
        }
        return out;
    }
}
