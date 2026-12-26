package me.tearsmilk.meteorfy.shop;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.hook.Hooks;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.util.Colors;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Writes the current shop as a ready menu file for DeluxeMenus or ChestCommands. */
public final class MenuExporter {

    private final MeteorFyPlugin plugin;

    public MenuExporter(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    public File export(boolean deluxe) throws IOException {
        YamlConfiguration out = new YamlConfiguration();
        String title = Colors.toAmpersand(plugin.messages().get("shop.title", "page", "1", "pages", "1"));
        if (deluxe) {
            out.set("menu_title", title);
            out.set("open_command", Collections.singletonList("meteorshop"));
            out.set("size", 54);
        } else {
            out.set("menu-settings.name", title);
            out.set("menu-settings.rows", 6);
            out.set("menu-settings.commands", Collections.singletonList("meteorshop"));
        }
        int slot = 9;
        for (MeteorType t : plugin.types().all()) {
            if (!t.sold || slot >= 54) {
                continue;
            }
            Material found = Hooks.isCustomRef(t.icon) ? null : Compat.material(t.icon);
            String base = found == null || !found.isItem() ? "MAGMA_BLOCK" : found.name();
            String name = Colors.toAmpersand(Messages.format(null, "&f" + t.name));
            String[] values = plugin.shop().values(t);
            if (plugin.placeholders()) {
                values[1] = "%meteorfy_price_" + t.id + "%"; // follows the config without a new export
            }
            List<String> lore = new ArrayList<>();
            for (String line : plugin.messages().rawList("shop.lore")) {
                for (String part : line.contains("{description}") ? t.description : Collections.singletonList(line)) {
                    lore.add(Colors.toAmpersand(Messages.format(null, line.replace("{description}", part)
                            .replace("{action}", plugin.messages().raw("shop.can-buy", "")), values)));
                }
            }
            String command = "meteor buy " + t.id;
            if (deluxe) {
                String p = "items." + t.id + ".";
                out.set(p + "material", Hooks.isCustomRef(t.icon) ? t.icon.replaceFirst(":", "-") : base);
                if (t.customModelData > 0 && !Hooks.isCustomRef(t.icon)) {
                    out.set(p + "model_data", t.customModelData);
                }
                out.set(p + "slot", slot);
                out.set(p + "display_name", name);
                out.set(p + "lore", lore);
                out.set(p + "click_commands", Collections.singletonList("[player] " + command));
            } else {
                String p = t.id + ".";
                out.set(p + "MATERIAL", base);
                out.set(p + "POSITION-X", slot % 9 + 1);
                out.set(p + "POSITION-Y", slot / 9 + 1);
                out.set(p + "NAME", name);
                out.set(p + "LORE", lore);
                out.set(p + "KEEP-OPEN", true);
                out.set(p + "ACTIONS", Collections.singletonList(command));
            }
            slot++;
        }
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/meteorfy_shop.yml");
        out.save(file);
        return file;
    }
}
