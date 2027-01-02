package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.util.Compat;
import me.tearsmilk.skillsfy.util.Items;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

/** Builds the buttons. Looks come from menus.yml, texts from the language file (gui.MENU.BUTTON). */
final class Icons {

    private final SkillsFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    Icons(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    /** A menu without anything in it. */
    Menu bare(Player player, String key, String title, int rows, String... values) {
        Menu menu = new Menu();
        String text = Messages.format(player, plugin.messages().raw("gui." + key + "." + title, key), values);
        menu.key = key + "|" + text;
        menu.inventory = Bukkit.createInventory(menu, rows * 9, text);
        return menu;
    }

    /** An empty menu with a frame of glass. */
    Menu menu(Player player, String key, int rows, String... values) {
        return menu(player, key, "title", rows, values);
    }

    Menu menu(Player player, String key, String title, int rows, String... values) {
        Menu menu = bare(player, key, title, rows, values);
        ItemStack side = pane(line(key, "frame", "LIGHT_BLUE_STAINED_GLASS_PANE"), Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        ItemStack corner = pane(line(key, "corner", "BLUE_STAINED_GLASS_PANE"), Material.BLUE_STAINED_GLASS_PANE);
        int last = menu.size() - 9;
        for (int slot = 0; slot < menu.size(); slot++) {
            boolean edge = slot % 9 == 0 || slot % 9 == 8;
            if (slot < 9 || slot >= last || edge) {
                menu.put(slot, (slot < 9 || slot >= last) && edge ? corner : side, null);
            }
        }
        return menu;
    }

    /** menus.yml: MENU.BUTTON, otherwise common.BUTTON. */
    String line(String menu, String button, String def) {
        String line = yaml.getString(menu + "." + button); // with an explicit default Bukkit would skip the bundled file
        line = line == null ? yaml.getString("common." + button) : line;
        return line == null ? def : line;
    }

    /** Glass without a name. */
    static ItemStack pane(String line, Material def) {
        ItemStack pane = item(line, def);
        ItemMeta meta = pane.getItemMeta();
        meta.setDisplayName(" ");
        pane.setItemMeta(meta);
        return pane;
    }

    /** A glass pane of a colour, "LIGHT_BLUE"; null = the usual one. */
    ItemStack glass(String colour) {
        Material m = colour == null ? null : Compat.material(colour + "_STAINED_GLASS_PANE");
        return m == null ? pane(line("window", "empty", "LIGHT_BLUE_STAINED_GLASS_PANE"), Material.LIGHT_BLUE_STAINED_GLASS_PANE) : pane(m.name(), m);
    }

    static ItemStack item(String line, Material def) {
        ItemStack item = Items.parse(line);
        return item == null ? new ItemStack(def) : item;
    }

    ItemStack button(Player player, String menu, String button, Material def, String... values) {
        return text(item(line(menu, button, null), def), player, menu, button, values);
    }

    /** Name and lines of gui.MENU.BUTTON, or gui.common.BUTTON, on a given item. A line that is only an empty value is left out. */
    ItemStack text(ItemStack item, Player player, String menu, String button, String... values) {
        String path = plugin.messages().raw("gui." + menu + "." + button + ".name", null) != null
                ? "gui." + menu + "." + button : "gui.common." + button;
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, plugin.messages().raw(path + ".name", button), values));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList(path + ".lore")) {
            String whole = line.startsWith("{") && line.endsWith("}") ? line.substring(1, line.length() - 1) : null;
            boolean skip = false;
            for (int i = 0; i + 1 < values.length; i += 2) {
                if (values[i].equals(whole)) {
                    skip = values[i + 1].isEmpty();
                    line = values[i + 1];
                }
            }
            if (!skip) {
                for (String part : line.split("\n", -1)) {
                    lore.add(Messages.format(player, part, values));
                }
            }
        }
        meta.setLore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    /** The shine without the line about it. */
    static ItemStack glow(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.addEnchant(Enchantment.LURE, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    /** The face of this player on a head. */
    static ItemStack face(ItemStack head, OfflinePlayer of) {
        if (head.getItemMeta() instanceof SkullMeta) {
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(of);
            head.setItemMeta(meta);
        }
        return head;
    }

    static ItemStack amount(ItemStack item, int n) {
        item.setAmount(Math.max(1, Math.min(Math.max(1, item.getMaxStackSize()), n)));
        return item;
    }
}
