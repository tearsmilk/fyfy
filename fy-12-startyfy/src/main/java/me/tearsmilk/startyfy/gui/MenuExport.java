package me.tearsmilk.startyfy.gui;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Colors;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Writes a ready main menu for DeluxeMenus or ChestCommands: a button for every part of the plugin that players use. */
public final class MenuExport {

    /** button, item, command, module */
    private static final String[][] BUTTONS = {{"spawn", "COMPASS", "spawn", "base"}, {"warps", "ENDER_PEARL", "warps", "base"},
            {"homes", "RED_BED", "homes", "base"}, {"kits", "CHEST", "kit", "base"}, {"skins", "PLAYER_HEAD", "skin", "skins"},
            {"claims", "SHIELD", "rg", "claims"}, {"premium", "GOLD_INGOT", "premium link", "premium"}};
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16};

    private MenuExport() {}

    public static File write(StartyFyPlugin plugin, boolean deluxe) throws IOException {
        YamlConfiguration out = new YamlConfiguration();
        String title = amp(plugin, "export.title");
        out.set(deluxe ? "menu_title" : "menu-settings.name", title);
        out.set(deluxe ? "open_command" : "menu-settings.commands", Collections.singletonList("menu"));
        out.set(deluxe ? "size" : "menu-settings.rows", deluxe ? 27 : 3);
        int n = 0;
        for (String[] b : BUTTONS) {
            Module m = plugin.modules().get(b[3]);
            if (m != null && m.on()) {
                List<String> lore = new ArrayList<>();
                plugin.messages().rawList("export." + b[0] + ".lore").forEach(l -> lore.add(Colors.toAmpersand(Messages.format(null, l))));
                item(out, deluxe, b[0], SLOTS[n++], b[1], amp(plugin, "export." + b[0] + ".name"), lore, Brand.command(b[2]));
            }
        }
        for (int slot = 0; slot < 27; slot++) {
            if (slot < 9 || slot >= 18 || slot % 9 == 0 || slot % 9 == 8) {
                boolean corner = (slot < 9 || slot >= 18) && (slot % 9 == 0 || slot % 9 == 8);
                item(out, deluxe, "frame" + slot, slot, corner ? "BLUE_STAINED_GLASS_PANE" : "CYAN_STAINED_GLASS_PANE", "&7", null, null);
            }
        }
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/startyfy.yml");
        out.save(file);
        return file;
    }

    private static String amp(StartyFyPlugin plugin, String key) {
        return Colors.toAmpersand(plugin.messages().get(key));
    }

    private static void item(YamlConfiguration out, boolean deluxe, String id, int slot, String material, String name, List<String> lore, String command) {
        String p = (deluxe ? "items." : "") + id + ".";
        out.set(p + (deluxe ? "material" : "MATERIAL"), material);
        out.set(p + (deluxe ? "display_name" : "NAME"), name);
        if (deluxe) {
            out.set(p + "slot", slot);
        } else {
            out.set(p + "POSITION-X", slot % 9 + 1);
            out.set(p + "POSITION-Y", slot / 9 + 1);
            out.set(p + "KEEP-OPEN", command == null);
        }
        if (lore != null) {
            out.set(p + (deluxe ? "lore" : "LORE"), lore);
        }
        if (command != null) {
            out.set(p + (deluxe ? "click_commands" : "ACTIONS"), deluxe ? Arrays.asList("[close]", "[player] " + command) : Collections.singletonList(command));
        }
    }
}
