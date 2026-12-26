package me.tearsmilk.totemsfy.shop;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.totem.Totem;
import me.tearsmilk.totemsfy.util.Colors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Writes the current shop as a ready menu file for DeluxeMenus or ChestCommands. */
public final class MenuExporter {

    private final TotemsFyPlugin plugin;

    public MenuExporter(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public File export(boolean deluxe) throws IOException {
        YamlConfiguration out = new YamlConfiguration();
        String title = Colors.toAmpersand(plugin.messages().get("shop.title", "page", "1", "pages", "1"));
        if (deluxe) {
            out.set("menu_title", title);
            out.set("open_command", Collections.singletonList("totemshop"));
            out.set("size", 54);
        } else {
            out.set("menu-settings.name", title);
            out.set("menu-settings.rows", 6);
            out.set("menu-settings.commands", Collections.singletonList("totemshop"));
        }
        int slot = 9;
        for (Totem t : plugin.totems().all()) {
            if (!t.inShop || slot >= 54) {
                continue;
            }
            ItemStack item = plugin.items().create(t);
            ItemMeta meta = item.getItemMeta();
            String name = Colors.toAmpersand(meta.getDisplayName());
            List<String> lore = new ArrayList<>();
            for (String line : meta.getLore()) {
                lore.add(Colors.toAmpersand(line));
            }
            String price = plugin.placeholders() ? "%totemsfy_price_" + t.id + "%" : plugin.purchases().price(t);
            for (String line : plugin.messages().rawList("shop.offer-lore")) {
                lore.add(Colors.toAmpersand(Colors.parse(line.replace("{price}", price))));
            }
            String command = "totems buy " + t.id;
            if (deluxe) {
                String p = "items." + t.id + ".";
                out.set(p + "material", material(t, item));
                if (t.customModelData > 0 && !t.item.contains(":")) {
                    out.set(p + "model_data", t.customModelData);
                }
                out.set(p + "slot", slot);
                out.set(p + "display_name", name);
                out.set(p + "lore", lore);
                out.set(p + "click_commands", Collections.singletonList("[player] " + command));
            } else {
                String p = t.id + ".";
                out.set(p + "MATERIAL", item.getType().name());
                out.set(p + "POSITION-X", slot % 9 + 1);
                out.set(p + "POSITION-Y", slot / 9 + 1);
                out.set(p + "NAME", name);
                out.set(p + "LORE", lore);
                out.set(p + "KEEP-OPEN", true);
                out.set(p + "ACTIONS", Collections.singletonList(command));
            }
            slot++;
        }
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/totemsfy_shop.yml");
        out.save(file);
        return file;
    }

    private static String material(Totem t, ItemStack item) {
        String[] ref = t.item.split(":", 2);
        return ref.length == 2 && !ref[0].equalsIgnoreCase("minecraft") ? ref[0].toLowerCase() + "-" + ref[1] : item.getType().name();
    }
}
