package me.tearsmilk.startyfy.custom;

import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.util.Heads;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** Builds the item of an {@link ItemSpec} for one player. On his thread. */
final class Look {

    private static final Method GLINT = method("setEnchantmentGlintOverride", Boolean.class);
    private static final Method HIDE_TOOLTIP = method("setHideTooltip", boolean.class);
    /** Old and new names of the same flag. */
    private static final String[][] FLAG_NAMES = {{"HIDE_POTION_EFFECTS", "HIDE_ADDITIONAL_TOOLTIP"}};

    private Look() {}

    private static Method method(String name, Class<?> type) {
        try {
            return ItemMeta.class.getMethod(name, type);
        } catch (NoSuchMethodException e) {
            return null; // older server
        }
    }

    /**
     * @param text fills in words, placeholders and colours of one line
     * @param skin the skin for a head by name, null while it is not known yet
     */
    static ItemStack build(ItemSpec it, Player viewer, UnaryOperator<String> text, Function<String, Skin> skin) {
        ItemStack item;
        if (it.head != null) {
            item = head(it.head, viewer, text, skin);
        } else {
            item = Icons.look(it.material, Material.BARRIER);
        }
        item.setAmount(it.amount);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        if (it.name != null) {
            meta.setDisplayName(text.apply(it.name));
        }
        if (!it.lore.isEmpty()) {
            List<String> lore = new ArrayList<>();
            for (String line : it.lore) {
                for (String part : text.apply(line).split("\n", -1)) {
                    lore.add(part);
                }
            }
            meta.setLore(lore);
        }
        if (it.model != null) {
            meta.setCustomModelData(it.model);
        }
        if (it.itemModel != null) {
            me.tearsmilk.startyfy.util.Compat.itemModel(meta, it.itemModel);
        }
        if (it.trimPattern != null) {
            trim(meta, it.trimPattern, it.trimMaterial);
        }
        if (it.glint != null) {
            glint(meta, it.glint);
        }
        for (String f : it.hideFlags) {
            if (f.equals("ALL")) {
                meta.addItemFlags(ItemFlag.values());
            } else {
                ItemFlag flag = flag(f);
                if (flag != null) {
                    meta.addItemFlags(flag);
                }
            }
        }
        if (it.hideTooltip && HIDE_TOOLTIP != null) {
            try {
                HIDE_TOOLTIP.invoke(meta, true);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the tooltip stays
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    /** An armor trim by reflection: the classes came with 1.19.4, the plugin is built against 1.16.5. A wrong id or old server: none. */
    private static void trim(ItemMeta meta, String pattern, String material) {
        try {
            Class<?> armor = Class.forName("org.bukkit.inventory.meta.ArmorMeta");
            if (!armor.isInstance(meta)) {
                return;
            }
            Class<?> materials = Class.forName("org.bukkit.inventory.meta.trim.TrimMaterial");
            Class<?> patterns = Class.forName("org.bukkit.inventory.meta.trim.TrimPattern");
            Class<?> trim = Class.forName("org.bukkit.inventory.meta.trim.ArmorTrim");
            Object m = constant(materials, material);
            Object p = constant(patterns, pattern);
            if (m != null && p != null) {
                armor.getMethod("setTrim", trim).invoke(meta, trim.getConstructor(materials, patterns).newInstance(m, p));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // no trims on this server
        }
    }

    /** TrimMaterial.EMERALD and the like, else from the registry of the server (patterns of data packs). */
    private static Object constant(Class<?> type, String id) {
        try {
            Object v = type.getField(id.toUpperCase(java.util.Locale.ROOT)).get(null);
            if (type.isInstance(v)) {
                return v;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not a field of the class
        }
        try {
            Object registry = org.bukkit.Bukkit.class.getMethod("getRegistry", Class.class).invoke(null, type);
            return registry == null ? null : registry.getClass().getMethod("get", org.bukkit.NamespacedKey.class).invoke(registry, org.bukkit.NamespacedKey.minecraft(id));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static ItemFlag flag(String name) {
        for (String n : names(name)) {
            try {
                return ItemFlag.valueOf(n);
            } catch (IllegalArgumentException ignored) {
                // another name on this version
            }
        }
        return null;
    }

    private static String[] names(String name) {
        for (String[] pair : FLAG_NAMES) {
            if (pair[0].equals(name) || pair[1].equals(name)) {
                return pair;
            }
        }
        return new String[] {name};
    }

    private static void glint(ItemMeta meta, boolean on) {
        if (GLINT != null) {
            try {
                GLINT.invoke(meta, on);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the old way below
            }
        }
        if (on) {
            meta.addEnchant(Enchantment.LURE, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
    }

    /** "{player}" = the one who looks, a long base64 value = that texture, else the name of a player. */
    @SuppressWarnings("deprecation")
    private static ItemStack head(String how, Player viewer, UnaryOperator<String> text, Function<String, Skin> skin) {
        String h = how.trim();
        if (h.length() > 60 && h.matches("[A-Za-z0-9+/=]+")) {
            ItemStack item = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) item.getItemMeta();
            Heads.texture(meta, h);
            item.setItemMeta(meta);
            return item;
        }
        String name = h.equalsIgnoreCase("{player}") ? viewer.getName() : me.tearsmilk.startyfy.util.Colors.parse(text.apply(h)).replaceAll("\u00a7.", "").trim();
        Skin s = name.isEmpty() ? null : skin.apply(name);
        if (s != null) {
            return Heads.of(s);
        }
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        Player online = viewer.getServer().getPlayerExact(name);
        if (online != null) {
            meta.setOwningPlayer(online);
        } else if (!name.isEmpty() && name.matches("[A-Za-z0-9_]{1,16}")) {
            meta.setOwner(name); // the client finds the face by the name
        }
        item.setItemMeta(meta);
        return item;
    }
}
