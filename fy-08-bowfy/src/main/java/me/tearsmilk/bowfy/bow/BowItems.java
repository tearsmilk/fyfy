package me.tearsmilk.bowfy.bow;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowType.Stat;
import me.tearsmilk.bowfy.bow.BowType.Wear;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Colors;
import me.tearsmilk.bowfy.util.Compat;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Creates bows and reads their state. Only the persistent data decides what an item
 * is: a renamed ordinary bow is never taken for one of ours.
 */
public final class BowItems {

    private final BowFyPlugin plugin;
    private final NamespacedKey idKey;
    private final NamespacedKey uniqueKey;
    private final NamespacedKey modeKey;
    private final NamespacedKey modesKey;
    private final NamespacedKey leftKey;
    private final NamespacedKey levelKey;
    /**
     * Shots fired but not yet written into the item: id of the bow -> how many. The item may be
     * in another slot, on the ground or offline by the time it can be written.
     */
    private final Map<String, Integer> owed = new ConcurrentHashMap<>();

    public BowItems(BowFyPlugin plugin) {
        this.plugin = plugin;
        this.idKey = new NamespacedKey(plugin, "id");
        this.uniqueKey = new NamespacedKey(plugin, "unique");
        this.modeKey = new NamespacedKey(plugin, "mode");
        this.modesKey = new NamespacedKey(plugin, "modes");
        this.leftKey = new NamespacedKey(plugin, "left");
        this.levelKey = new NamespacedKey(plugin, "levels");
    }

    /** @return the state, or null when the item is not a bow of this plugin */
    public BowState read(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || !stack.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer data = stack.getItemMeta().getPersistentDataContainer();
        String id = data.get(idKey, PersistentDataType.STRING);
        BowType type = plugin.bows().get(id);
        if (type == null) {
            return null;
        }
        String modes = data.getOrDefault(modesKey, PersistentDataType.STRING, "");
        BowState s = new BowState(type, data.getOrDefault(uniqueKey, PersistentDataType.STRING, ""),
                modes.isEmpty() ? Collections.emptyList() : Arrays.asList(modes.split(",")),
                data.getOrDefault(modeKey, PersistentDataType.STRING, ""),
                Math.min(type.wearMax, data.getOrDefault(leftKey, PersistentDataType.INTEGER, type.wearMax)));
        s.left = Math.max(0, s.left - owed.getOrDefault(s.unique, 0));
        int[] levels = data.getOrDefault(levelKey, PersistentDataType.INTEGER_ARRAY, new int[0]);
        for (Stat stat : Stat.values()) {
            s.level(stat, stat.ordinal() < levels.length ? levels[stat.ordinal()] : 0);
        }
        return s;
    }

    public ItemStack create(BowType type, Mode start) {
        BowState s = new BowState(type, UUID.randomUUID().toString(), type.modes, "", type.wearMax);
        if (start != null) {
            s.modes.add(start.id);
            s.mode = start.id;
        } else if (!type.modes.isEmpty()) {
            s.mode = type.modes.get(0);
        }
        ItemStack item = Hooks.isCustomRef(type.item) ? Hooks.item(type.item) : null;
        boolean custom = item != null;
        if (item == null) {
            Material m = Material.matchMaterial(type.item);
            item = new ItemStack(m == null || !m.isItem() || m == Material.AIR ? Material.BOW : m);
        }
        item.setAmount(1);
        ItemMeta meta = item.getItemMeta();
        if (!custom) { // a Nexo/Oraxen/ItemsAdder item keeps its own model
            if (type.customModelData > 0) {
                meta.setCustomModelData(type.customModelData);
            }
            if (!type.itemModel.isEmpty()) {
                Compat.itemModel(meta, type.itemModel);
            }
        }
        for (Enchantment e : Enchantment.values()) {
            int level = type.enchants.integer(e.getKey().getKey(), 0);
            if (level > 0) {
                meta.addEnchant(e, level, true);
            }
        }
        if (type.glint && !meta.hasEnchants()) {
            Enchantment unbreaking = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
            if (unbreaking != null) {
                meta.addEnchant(unbreaking, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        }
        if (type.wear != Wear.DURABILITY) {
            meta.setUnbreakable(true);
        }
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return write(item, s);
    }

    /** One more shot was fired with this bow; the next {@link #write} puts it into the item. */
    public void owe(String unique) {
        owed.merge(unique, 1, Integer::sum);
    }

    public boolean owes(String unique) {
        return owed.containsKey(unique);
    }

    /** A copy of the item with this state, a fresh name and a fresh description. */
    public ItemStack write(ItemStack stack, BowState s) {
        owed.remove(s.unique); // read() has already counted it
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(idKey, PersistentDataType.STRING, s.type.id);
        data.set(uniqueKey, PersistentDataType.STRING, s.unique);
        data.set(modeKey, PersistentDataType.STRING, s.mode == null ? "" : s.mode);
        data.set(modesKey, PersistentDataType.STRING, String.join(",", s.modes));
        data.set(leftKey, PersistentDataType.INTEGER, s.left);
        int[] levels = new int[Stat.values().length];
        for (Stat stat : Stat.values()) {
            levels[stat.ordinal()] = s.stored(stat);
        }
        data.set(levelKey, PersistentDataType.INTEGER_ARRAY, levels);
        Mode mode = plugin.modes().get(s.mode);
        String modeName = mode == null ? plugin.messages().plain("item.no-mode") : mode.name;
        meta.setDisplayName(text(plugin.messages().raw("item.name", "{bow} &8[{mode}&8]")
                .replace("{bow}", s.type.name).replace("{mode}", modeName)));
        meta.setLore(lore(s, mode, modeName));
        int durability = copy.getType().getMaxDurability();
        if (s.type.wear == Wear.DURABILITY && meta instanceof Damageable && durability > 1) {
            double used = 1D - (double) s.left / s.type.wearMax;
            ((Damageable) meta).setDamage(Math.max(0, Math.min(durability - 1, (int) Math.round(used * durability))));
        }
        copy.setItemMeta(meta);
        return copy;
    }

    private List<String> lore(BowState s, Mode mode, String modeName) {
        List<String> out = new ArrayList<>();
        for (String line : plugin.messages().rawList("item.lore")) {
            if (line.contains("{description}")) {
                for (String d : s.type.description) {
                    out.add(text(line.replace("{description}", d)));
                }
            } else if (line.contains("{mode_description}")) {
                if (mode != null) {
                    for (String d : mode.description) {
                        out.add(text(line.replace("{mode_description}", d)));
                    }
                }
            } else if (line.contains("{wear}")) {
                if (s.type.wear != Wear.NONE) {
                    out.add(text(line.replace("{wear}", plugin.messages().raw("item.wear-" + s.type.wear.name().toLowerCase(Locale.ROOT), "")
                            .replace("{left}", String.valueOf(s.left)).replace("{max}", String.valueOf(s.type.wearMax)))));
                }
            } else {
                for (Stat stat : Stat.values()) {
                    String key = stat.name().toLowerCase(Locale.ROOT);
                    line = line.replace("{" + key + "}", String.valueOf(s.level(stat)))
                            .replace("{" + key + "_max}", String.valueOf(s.type.upgrades.get(stat).max));
                }
                out.add(text(line.replace("{rarity}", s.type.rarity.name).replace("{mode}", modeName)
                        .replace("{mode_rarity}", mode == null ? "" : mode.rarity.name)
                        .replace("{count}", String.valueOf(s.modes.size()))));
            }
        }
        return out;
    }

    public static String text(String raw) {
        return Colors.parse(Hooks.glyphs(raw));
    }

    /** Whether the player may shoot this mode with this bow. */
    public boolean canUse(Player player, BowState s, Mode mode) {
        return mode != null && s.type.allows(mode.id) && player.hasPermission("bowfy.mode." + mode.id)
                && (s.modes.contains(mode.id) || player.hasPermission("bowfy.allmodes"));
    }

    /** The modes the player can switch to, in the order of modes.yml. */
    public List<Mode> usable(Player player, BowState s) {
        List<Mode> out = new ArrayList<>();
        for (Mode m : plugin.modes().all()) {
            if (canUse(player, s, m)) {
                out.add(m);
            }
        }
        return out;
    }
}
