package me.tearsmilk.buyerfy.hook;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.util.Colors;
import me.tearsmilk.buyerfy.util.Palette;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Writes the buyer as ready files for other menu plugins, one for every category. A click there is a command of ours, so all rules stay. */
public final class MenuExporter {

    private final BuyerFyPlugin plugin;

    public MenuExporter(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Our placeholders stay in the text: the other plugin fills them in every time. */
    private static String amp(String text) {
        return Colors.toAmpersand(Colors.parse(Hooks.glyphs(Palette.apply(text))));
    }

    /** @param deluxe DeluxeMenus, otherwise ChestCommands. @return the folder with the files */
    public File export(boolean deluxe) throws IOException {
        File folder = new File(plugin.getDataFolder(), deluxe ? "export/DeluxeMenus/gui_menus" : "export/ChestCommands/menu");
        for (String category : plugin.catalog().categories.keySet()) {
            YamlConfiguration y = new YamlConfiguration();
            String title = amp(plugin.messages().raw("categories." + category, category));
            String command = "buyer_" + category;
            if (deluxe) {
                y.set("menu_title", title);
                y.set("open_command", Collections.singletonList(command));
                y.set("size", 54);
                y.set("update_interval", 5);
            } else {
                y.set("menu-settings.name", title);
                y.set("menu-settings.rows", 6);
                y.set("menu-settings.commands", Collections.singletonList(command));
            }
            int slot = 0;
            for (Goods g : plugin.catalog().goods) {
                if (!g.category.equals(category) || slot >= 54) {
                    continue;
                }
                String material = plugin.icons().goods(g).getType().name();
                List<String> lore = new ArrayList<>(Arrays.asList(amp(plugin.messages().raw("export.price", "{price}").replace("{price}", "%buyerfy_price_" + g.key + "%")),
                        amp(plugin.messages().raw("export.limit", "{limit}").replace("{limit}", "%buyerfy_limit_" + g.key + "%"))));
                if (deluxe) {
                    String at = "items." + g.key + ".";
                    y.set(at + "material", material);
                    y.set(at + "slot", slot);
                    y.set(at + "update", true);
                    y.set(at + "display_name", amp(plugin.name(g, false)));
                    y.set(at + "lore", lore);
                    y.set(at + "left_click_commands", Collections.singletonList("[player] buyerfy sell " + g.key + " stack"));
                    y.set(at + "right_click_commands", Collections.singletonList("[player] buyerfy sell " + g.key + " one"));
                    y.set(at + "shift_left_click_commands", Collections.singletonList("[player] buyerfy sell " + g.key + " all"));
                } else {
                    String at = g.key + ".";
                    y.set(at + "MATERIAL", material);
                    y.set(at + "POSITION-X", slot % 9 + 1);
                    y.set(at + "POSITION-Y", slot / 9 + 1);
                    y.set(at + "NAME", amp(plugin.name(g, false)));
                    y.set(at + "LORE", lore);
                    y.set(at + "KEEP-OPEN", true);
                    y.set(at + "ACTIONS", Collections.singletonList("buyerfy sell " + g.key + " stack"));
                }
                slot++;
            }
            y.save(new File(folder, "buyerfy_" + category + ".yml"));
        }
        return folder;
    }
}
