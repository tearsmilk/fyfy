package me.tearsmilk.volcanofy.gui;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.util.Items;
import me.tearsmilk.volcanofy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Builds menu items. Looks come from menus.yml, texts from the language file (gui.MENU.BUTTON). */
public final class Icons {

    private final VolcanoFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Icons(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public Menu menu(Player player, String key, int rows, String... values) {
        String title = Messages.format(player, plugin.messages().raw("gui." + key + ".title", key), values);
        Menu menu = new Menu(Bukkit.createInventory(null, rows * 9, title));
        ItemStack side = pane(key + ".frame", Material.GRAY_STAINED_GLASS_PANE);
        ItemStack corner = pane(key + ".corner", Material.BLACK_STAINED_GLASS_PANE);
        int last = menu.size() - 9;
        for (int slot = 0; slot < menu.size(); slot++) {
            int column = slot % 9;
            boolean edge = column == 0 || column == 8;
            if (slot < 9 || slot >= last || edge) {
                menu.put(slot, (slot < 9 || slot >= last) && edge ? corner : side, null);
            }
        }
        return menu;
    }

    private ItemStack pane(String key, Material def) {
        String line = yaml.getString(key);
        ItemStack pane = "none".equalsIgnoreCase(line) ? null : look(line, def);
        if (pane != null) {
            ItemMeta meta = pane.getItemMeta();
            meta.setDisplayName(" ");
            pane.setItemMeta(meta);
        }
        return pane;
    }

    /** An item written as in volcanoes.yml; the default when the server does not know it. */
    public static ItemStack look(String line, Material def) {
        ItemStack item = Items.parse(line);
        return item == null ? new ItemStack(def) : item;
    }

    /** Look and text of a button: MENU.BUTTON in menus.yml, or common.BUTTON. */
    public ItemStack button(Player player, String menu, String button, Material def, String... values) {
        String line = yaml.getString(menu + "." + button);
        return text(look(line != null ? line : yaml.getString("common." + button), def), player, menu, button, values);
    }

    /** How a button is written in menus.yml. */
    public String line(String menu, String button, String def) {
        return yaml.getString(menu + "." + button, def);
    }

    /** The icon of a theme, or null when menus.yml has none. */
    public String theme(String id) {
        return yaml.getString("themes." + id);
    }

    /** A line that consists of one {placeholder} with line breaks becomes several lines, or none when it is empty. */
    public ItemStack text(ItemStack item, Player player, String menu, String button, String... values) {
        String path = plugin.messages().raw("gui." + menu + "." + button + ".name", null) != null
                ? "gui." + menu + "." + button : "gui.common." + button;
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, plugin.messages().raw(path + ".name", button), values));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList(path + ".lore")) {
            lore.addAll(lines(player, line, values));
        }
        meta.setLore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    private static List<String> lines(Player player, String line, String... values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            String tag = "{" + values[i] + "}";
            if (line.contains(tag) && (values[i + 1].isEmpty() || values[i + 1].contains("\n"))) {
                List<String> out = new ArrayList<>();
                if (!values[i + 1].isEmpty()) {
                    for (String part : values[i + 1].split("\n")) {
                        out.addAll(lines(player, line.replace(tag, part), values));
                    }
                }
                return out;
            }
        }
        return Arrays.asList(Messages.format(player, line, values));
    }

    /** Add lines under what the item says already. */
    public static ItemStack more(ItemStack item, List<String> lines) {
        ItemMeta meta = item.getItemMeta();
        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lore.addAll(lines);
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** Enchantment shine without the enchantment line. */
    public static ItemStack glow(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.addEnchant(Enchantment.LURE, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }
}
