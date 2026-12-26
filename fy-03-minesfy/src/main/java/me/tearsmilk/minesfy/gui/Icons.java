package me.tearsmilk.minesfy.gui;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.hook.Hooks;
import me.tearsmilk.minesfy.mine.MineType;
import me.tearsmilk.minesfy.util.Compat;
import me.tearsmilk.minesfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Builds menu items. Looks come from menus.yml, texts from the language file (gui.<key>). */
public final class Icons {

    private final MinesFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Icons(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public Menu menu(Player player, String key, int rows, String... values) {
        return titled(player, plugin.messages().raw("gui." + key + ".title", key), rows, values);
    }

    /** The item a config asks for: material, nexo:, oraxen: or itemsadder: id. */
    public ItemStack custom(String ref, Material def) {
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        Material m = item != null || ref.isEmpty() ? null : Material.matchMaterial(ref);
        return item != null ? item : new ItemStack(m == null || !m.isItem() || m.isAir() ? def : m);
    }

    public Menu titled(Player player, String text, int rows, String... values) {
        String title = Messages.format(player, text, values);
        Menu menu = new Menu(Bukkit.createInventory(null, rows * 9, title));
        if (yaml.getBoolean("filler.enabled", true)) {
            ItemStack glass = look("filler", Material.GRAY_STAINED_GLASS_PANE);
            text(glass, player, " ", new ArrayList<>());
            for (int i = 0; i < 9; i++) {
                menu.put(rows * 9 - 9 + i, glass, null);
            }
        }
        return menu;
    }

    /** A pane without a name. A menu that looks like a panel is drawn with these. */
    public ItemStack pane(Player player, String ref, String key, Material def) {
        ItemStack pane = ref.isEmpty() ? look(key, def) : custom(ref, def);
        text(pane, player, " ", new ArrayList<>());
        return pane;
    }

    /** Enchantment shine without the enchantment line. */
    public static ItemStack glow(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        Enchantment any = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
        if (meta != null && any != null) {
            meta.addEnchant(any, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack look(String key, Material def) {
        ConfigurationSection s = yaml.getConfigurationSection(key);
        String ref = s == null ? "" : s.getString("item", "");
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (item == null) {
            Material m = Material.matchMaterial(ref);
            item = new ItemStack(m == null || !m.isItem() || m == Material.AIR ? def : m);
        }
        if (s != null) {
            ItemMeta meta = item.getItemMeta();
            if (s.getInt("custom-model-data", 0) > 0) {
                meta.setCustomModelData(s.getInt("custom-model-data"));
            }
            if (!s.getString("item-model", "").isEmpty()) {
                Compat.itemModel(meta, s.getString("item-model", ""));
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private void text(ItemStack item, Player player, String name, List<String> lore, String... values) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, name, values));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            if (line.contains("{blocks}") || line.contains("{chances}")) {
                String tag = line.contains("{blocks}") ? "blocks" : "chances";
                for (int i = 0; i + 1 < values.length; i += 2) {
                    if (values[i].equals(tag) && !values[i + 1].isEmpty()) {
                        for (String part : values[i + 1].split("\n")) {
                            out.add(Messages.format(player, line.replace("{" + tag + "}", part)));
                        }
                    }
                }
            } else {
                out.add(Messages.format(player, line, values));
            }
        }
        meta.setLore(out);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
    }

    /** A button of a menu: gui.<menu>.<button> in the texts, <menu>.<button> or common.<button> in menus.yml. */
    public ItemStack button(Player player, String menu, String button, Material def, String... values) {
        String key = yaml.isConfigurationSection(menu + "." + button) ? menu + "." + button : "common." + button;
        return item(look(key, def), player, menu, button, values);
    }

    public ItemStack item(ItemStack base, Player player, String menu, String button, String... values) {
        String path = plugin.messages().raw("gui." + menu + "." + button + ".name", null) != null
                ? "gui." + menu + "." + button : "gui.common." + button;
        text(base, player, plugin.messages().raw(path + ".name", button), plugin.messages().rawList(path + ".lore"), values);
        return base;
    }

    /** The icon of a type: its own, otherwise its most valuable-looking (rarest) block. */
    public ItemStack type(MineType t) {
        if (Hooks.isCustomRef(t.icon)) {
            ItemStack custom = Hooks.item(t.icon);
            if (custom != null) {
                return custom;
            }
        }
        for (String option : t.icon.split("\\|")) {
            Material m = option.isEmpty() ? null : Material.matchMaterial(option);
            if (m != null && m.isItem() && !m.isAir()) {
                return new ItemStack(m);
            }
        }
        Material best = null;
        double share = Double.MAX_VALUE;
        for (Map.Entry<String, Double> e : t.blocks.entrySet()) {
            BlockData d = MineType.parse(e.getKey());
            if (d != null && d.getMaterial().isItem() && !d.getMaterial().isAir() && e.getValue() > 0 && e.getValue() < share) {
                best = d.getMaterial();
                share = e.getValue();
            }
        }
        return new ItemStack(best == null ? Material.STONE : best);
    }

    public static ItemStack block(BlockData data, Material def) {
        return new ItemStack(data != null && data.getMaterial().isItem() && !data.getMaterial().isAir() ? data.getMaterial() : def);
    }
}
