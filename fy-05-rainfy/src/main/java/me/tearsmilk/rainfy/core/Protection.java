package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.hook.Hooks;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.ItemSpec;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Player;

import java.util.List;

/** What saves a player under open sky: a helmet, the umbrella, any listed item. */
public final class Protection {

    /** Any helmet counts. */
    boolean helmet;
    /** "umbrella", materials or custom item ids. Works in hands and on the head. */
    List<String> items;
    /** Durability taken from the protecting item every second. */
    int wear;

    static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** @return the slot of the item that protects, or null */
    EquipmentSlot find(RainFyPlugin plugin, Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack head = inv.getHelmet();
        if (helmet && head != null && head.getType() != Material.AIR) {
            return EquipmentSlot.HEAD;
        }
        for (String ref : items) {
            if (matches(plugin, inv.getItemInMainHand(), ref)) {
                return EquipmentSlot.HAND;
            }
            if (matches(plugin, inv.getItemInOffHand(), ref)) {
                return EquipmentSlot.OFF_HAND;
            }
            if (matches(plugin, head, ref)) {
                return EquipmentSlot.HEAD;
            }
        }
        return null;
    }

    /** @param ref umbrella, a material or a custom item id */
    public static boolean matches(RainFyPlugin plugin, ItemStack stack, String ref) {
        if (stack == null || stack.getType() == Material.AIR) {
            return false;
        }
        if (ref.equalsIgnoreCase("umbrella")) {
            return stack.hasItemMeta() && stack.getItemMeta().getPersistentDataContainer().has(plugin.umbrellaKey(), PersistentDataType.BYTE);
        }
        if (Hooks.isCustomRef(ref)) {
            return Hooks.isItem(stack, ref);
        }
        return stack.getType() == Material.matchMaterial(ref);
    }

    public static ItemStack umbrella(RainFyPlugin plugin) {
        ItemStack stack = new ItemSpec(plugin.conf().sub("umbrella"), "SHIELD").create(null);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (!meta.hasDisplayName()) {
                meta.setDisplayName(plugin.messages().get("umbrella.name"));
            }
            if (!meta.hasLore()) {
                java.util.List<String> lore = new java.util.ArrayList<>();
                for (String line : plugin.messages().rawList("umbrella.lore")) {
                    lore.add(me.tearsmilk.rainfy.util.Messages.format(null, line));
                }
                meta.setLore(lore);
            }
            meta.getPersistentDataContainer().set(plugin.umbrellaKey(), PersistentDataType.BYTE, (byte) 1);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static ItemStack get(PlayerInventory inv, EquipmentSlot slot) {
        switch (slot) {
            case HAND: return inv.getItemInMainHand();
            case OFF_HAND: return inv.getItemInOffHand();
            case HEAD: return inv.getHelmet();
            case CHEST: return inv.getChestplate();
            case LEGS: return inv.getLeggings();
            default: return inv.getBoots();
        }
    }

    private static void set(PlayerInventory inv, EquipmentSlot slot, ItemStack stack) {
        switch (slot) {
            case HAND: inv.setItemInMainHand(stack); break;
            case OFF_HAND: inv.setItemInOffHand(stack); break;
            case HEAD: inv.setHelmet(stack); break;
            case CHEST: inv.setChestplate(stack); break;
            case LEGS: inv.setLeggings(stack); break;
            default: inv.setBoots(stack);
        }
    }

    /** Take durability; the item breaks at the end. Unbreakable items and things without durability stay whole. */
    public static void wear(Player player, EquipmentSlot slot, int points) {
        ItemStack stack = get(player.getInventory(), slot);
        if (points <= 0 || stack == null || stack.getType().getMaxDurability() <= 0 || !player.getGameMode().name().matches("SURVIVAL|ADVENTURE")) {
            return;
        }
        ItemMeta meta = stack.getItemMeta();
        if (!(meta instanceof Damageable) || meta.isUnbreakable()) {
            return;
        }
        int damage = ((Damageable) meta).getDamage() + points;
        if (damage >= stack.getType().getMaxDurability()) {
            set(player.getInventory(), slot, null);
            Compat.sound(player.getLocation(), "entity.item.break", 1f, 1f);
            return;
        }
        ((Damageable) meta).setDamage(damage);
        stack.setItemMeta(meta);
        set(player.getInventory(), slot, stack);
    }

    /** Wear every worn piece of armour. */
    public static void wearArmor(Player player, int points) {
        for (EquipmentSlot slot : ARMOR) {
            wear(player, slot, points);
        }
    }
}
