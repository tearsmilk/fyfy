package me.tearsmilk.bowfy.shop;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowItems;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Colors;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Writes the current shop as a ready menu file for DeluxeMenus or ChestCommands. */
public final class MenuExporter {

    private static final int SIZE = 54;

    private final BowFyPlugin plugin;

    public MenuExporter(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    public File export(boolean deluxe) throws IOException {
        YamlConfiguration out = new YamlConfiguration();
        String title = Colors.toAmpersand(plugin.messages().get("gui.shop.title", "page", "1", "pages", "1"));
        if (deluxe) {
            out.set("menu_title", title);
            out.set("open_command", Collections.singletonList("bowshop"));
            out.set("size", SIZE);
        } else {
            out.set("menu-settings.name", title);
            out.set("menu-settings.rows", SIZE / 9);
            out.set("menu-settings.commands", Collections.singletonList("bowshop"));
        }
        int slot = 0;
        for (BowType t : plugin.bows().sold()) {
            if (slot < SIZE) {
                put(out, deluxe, slot++, "bow_" + t.id, t.item, t.name, t.description, t.rarity.name,
                        "price_bow_" + t.id, plugin.purchases().price(t.price, t.currency), "bow buy bow " + t.id, t.customModelData);
            }
        }
        slot = Math.min(SIZE, (slot + 17) / 9 * 9); // one empty row between bows and modes
        for (Mode m : plugin.modes().sold()) {
            if (slot < SIZE) {
                put(out, deluxe, slot++, "mode_" + m.id, m.icon, m.name, m.description, m.rarity.name,
                        "price_mode_" + m.id, plugin.purchases().price(m.price, m.currency), "bow buy mode " + m.id, 0);
            }
        }
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/bowfy_shop.yml");
        out.save(file);
        return file;
    }

    private void put(YamlConfiguration out, boolean deluxe, int slot, String id, String item, String name, List<String> description,
                     String rarity, String placeholder, String price, String command, int modelData) {
        List<String> lore = new ArrayList<>();
        lore.add(show(rarity));
        for (String d : description) {
            lore.add(show("&7" + d));
        }
        String shown = plugin.placeholders() ? "%bowfy_" + placeholder + "%" : price;
        for (String line : plugin.messages().rawList("gui.shop.offer-lore")) {
            line = line.replace("{action}", plugin.messages().raw("gui.shop.can-buy", ""));
            lore.add(show(line.replace("{price}", shown)));
        }
        Material m = Material.matchMaterial(item);
        String material = m == null ? "PAPER" : m.name();
        String[] ref = item.split(":", 2);
        if (deluxe) {
            String p = "items." + id + ".";
            out.set(p + "material", ref.length == 2 && !ref[0].equalsIgnoreCase("minecraft")
                    ? ref[0].toLowerCase(Locale.ROOT) + "-" + ref[1] : material);
            if (modelData > 0 && ref.length < 2) {
                out.set(p + "model_data", modelData);
            }
            out.set(p + "slot", slot);
            out.set(p + "display_name", show(name));
            out.set(p + "lore", lore);
            out.set(p + "click_commands", Collections.singletonList("[player] " + command));
        } else {
            String p = id + ".";
            out.set(p + "MATERIAL", material);
            out.set(p + "POSITION-X", slot % 9 + 1);
            out.set(p + "POSITION-Y", slot / 9 + 1);
            out.set(p + "NAME", show(name));
            out.set(p + "LORE", lore);
            out.set(p + "KEEP-OPEN", true);
            out.set(p + "ACTIONS", Collections.singletonList(command));
        }
    }

    private static String show(String text) {
        return Colors.toAmpersand(BowItems.text(text));
    }
}
