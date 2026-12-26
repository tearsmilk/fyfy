package me.tearsmilk.chestfy.shop;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.gui.Icons;
import me.tearsmilk.chestfy.util.Colors;
import me.tearsmilk.chestfy.util.Messages;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Writes a ready menu for DeluxeMenus or ChestCommands: open the storage and buy slots. Numbers
 * and prices are PlaceholderAPI placeholders; the money is taken by /cfy buy, never by the menu.
 */
public final class MenuExporter {

    private final ChestFyPlugin plugin;

    public MenuExporter(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    private static String amp(String text, String... values) {
        return Colors.toAmpersand(Messages.format(null, text, values));
    }

    public File export(boolean deluxe) throws IOException {
        YamlConfiguration out = new YamlConfiguration();
        String title = amp(plugin.messages().raw("export.menu.title", "Storage"));
        if (deluxe) {
            out.set("menu_title", title);
            out.set("open_command", Collections.singletonList("chestmenu"));
            out.set("size", 27);
            out.set("update_interval", 5);
        } else {
            out.set("menu-settings.name", title);
            out.set("menu-settings.rows", 3);
            out.set("menu-settings.commands", Collections.singletonList("chestmenu"));
            out.set("menu-settings.auto-refresh", 5);
        }
        item(out, deluxe, "open", 4, "ENDER_CHEST", "open", "cfy", true);
        List<Integer> amounts = plugin.purchases().currencies().isEmpty() ? Collections.emptyList() : plugin.purchases().amounts();
        int[] slots = Icons.spread(amounts.size(), 1);
        for (int i = 0; i < slots.length; i++) {
            item(out, deluxe, "buy" + amounts.get(i), slots[i], "EMERALD", "buy", "cfy buy " + amounts.get(i), false,
                    "amount", String.valueOf(amounts.get(i)));
        }
        frame(out, deluxe);
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/chestfy.yml");
        out.save(file);
        return file;
    }

    /** The same border as in the menus of this plugin; slot 4 is the button that opens the storage. */
    private static void frame(ConfigurationSection out, boolean deluxe) {
        for (int slot = 0; slot < 27; slot++) {
            boolean end = slot < 9 || slot >= 18;
            boolean edge = slot % 9 == 0 || slot % 9 == 8;
            if (slot == 4 || !end && !edge) {
                continue;
            }
            String p = (deluxe ? "items." : "") + "frame" + slot + ".";
            String material = end && edge ? "PURPLE_STAINED_GLASS_PANE" : "MAGENTA_STAINED_GLASS_PANE";
            if (deluxe) {
                out.set(p + "material", material);
                out.set(p + "slot", slot);
                out.set(p + "display_name", "&7");
            } else {
                out.set(p + "MATERIAL", material);
                out.set(p + "POSITION-X", slot % 9 + 1);
                out.set(p + "POSITION-Y", slot / 9 + 1);
                out.set(p + "NAME", "&7");
                out.set(p + "KEEP-OPEN", true);
            }
        }
    }

    private void item(ConfigurationSection out, boolean deluxe, String id, int slot, String material, String text,
                      String command, boolean close, String... values) {
        String name = amp(plugin.messages().raw("export.menu." + text + ".name", text), values);
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("export.menu." + text + ".lore")) {
            lore.add(amp(line, values));
        }
        if (deluxe) {
            String p = "items." + id + ".";
            out.set(p + "material", material);
            out.set(p + "slot", slot);
            out.set(p + "update", true);
            out.set(p + "display_name", name);
            out.set(p + "lore", lore);
            out.set(p + "click_commands", close ? Arrays.asList("[close]", "[player] " + command)
                    : Arrays.asList("[player] " + command, "[refresh]"));
        } else {
            String p = id + ".";
            out.set(p + "MATERIAL", material);
            out.set(p + "POSITION-X", slot % 9 + 1);
            out.set(p + "POSITION-Y", slot / 9 + 1);
            out.set(p + "NAME", name);
            out.set(p + "LORE", lore);
            out.set(p + "KEEP-OPEN", !close);
            out.set(p + "ACTIONS", Collections.singletonList(command));
        }
    }
}
