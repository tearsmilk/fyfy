package me.tearsmilk.minesfy.shop;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.mine.MineType;
import me.tearsmilk.minesfy.util.Colors;
import me.tearsmilk.minesfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Writes the shop of a mine as a ready file for other menu plugins. */
public final class MenuExporter {

    public enum Target { DELUXEMENUS, CHESTCOMMANDS, ECONOMYSHOPGUI }

    private static final class Entry {
        Material material;
        String name;
        List<String> lore = new ArrayList<>();
        String command;
        String link;
        double price;
    }

    private final MinesFyPlugin plugin;

    public MenuExporter(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    private static String amp(String text) {
        return Colors.toAmpersand(Messages.format(null, text));
    }

    private List<Entry> entries(Mine m) {
        List<Entry> out = new ArrayList<>();
        for (MineType t : plugin.store().types()) {
            if (!t.usable() || !m.types.containsKey(t.id) && !plugin.getConfig().getBoolean("shop.sell-all-types", false)) {
                continue;
            }
            Entry e = new Entry();
            ItemStack icon = plugin.icons().type(t);
            e.material = icon.getType();
            e.name = amp(t.name);
            e.lore.add(amp(plugin.store().rarity(t.rarity).name));
            for (String b : plugin.info().blocks(t, 6)) {
                e.lore.add(amp("&8• &7" + b));
            }
            e.price = plugin.store().price(t);
            e.lore.add(amp(plugin.messages().raw("shop.price-line", "&7{price}").replace("{price}", plugin.shop().money(plugin.shop().economy(), e.price))));
            e.command = "mines buy " + m.id + " " + t.id;
            e.link = m.id + " " + t.id;
            out.add(e);
        }
        Entry reset = new Entry();
        reset.material = Material.TNT;
        reset.name = amp(plugin.messages().raw("gui.shop.reset.name", "&cReset"));
        reset.price = plugin.shop().resetPrice(m);
        reset.lore.add(amp(plugin.messages().raw("shop.price-line", "&7{price}").replace("{price}", plugin.shop().money(plugin.shop().economy(), reset.price))));
        reset.command = "mines buyreset " + m.id;
        reset.link = m.id + " @reset";
        out.add(reset);
        return out;
    }

    public File export(Target target, Mine m) throws IOException {
        List<Entry> entries = entries(m);
        File base = new File(plugin.getDataFolder(), "export");
        String title = amp(plugin.messages().raw("gui.shop.title", "Shop").replace("{mine}", m.name));
        String file = "minesfy_" + m.id;
        YamlConfiguration y = new YamlConfiguration();
        switch (target) {
            case DELUXEMENUS: {
                y.set("menu_title", title);
                y.set("open_command", Collections.singletonList("mineshop_" + m.id));
                y.set("size", 54);
                int slot = 0;
                for (Entry e : entries) {
                    String p = "items.item" + slot + ".";
                    y.set(p + "material", e.material.name());
                    y.set(p + "slot", slot++);
                    y.set(p + "display_name", e.name);
                    y.set(p + "lore", e.lore);
                    y.set(p + "click_commands", Collections.singletonList("[player] " + e.command));
                    if (slot >= 54) {
                        break;
                    }
                }
                File f = new File(base, "DeluxeMenus/gui_menus/" + file + ".yml");
                y.save(f);
                return f;
            }
            case CHESTCOMMANDS: {
                y.set("menu-settings.name", title);
                y.set("menu-settings.rows", 6);
                y.set("menu-settings.commands", Collections.singletonList("mineshop_" + m.id));
                int slot = 0;
                for (Entry e : entries) {
                    String p = "item" + slot + ".";
                    y.set(p + "MATERIAL", e.material.name());
                    y.set(p + "POSITION-X", slot % 9 + 1);
                    y.set(p + "POSITION-Y", slot / 9 + 1);
                    y.set(p + "NAME", e.name);
                    y.set(p + "LORE", e.lore);
                    y.set(p + "ACTIONS", Collections.singletonList(e.command));
                    if (++slot >= 54) {
                        break;
                    }
                }
                File f = new File(base, "ChestCommands/menu/" + file + ".yml");
                y.save(f);
                return f;
            }
            default: {
                String section = "MinesFy_" + m.id;
                y.set("enable", true);
                y.set("title", title);
                y.set("hidden", false);
                y.set("sub-section", false);
                y.set("display-item", false);
                y.set("item.material", "DIAMOND_PICKAXE");
                y.set("item.displayname", title);
                y.set("item.name", title);
                File f = new File(base, "EconomyShopGUI/sections/" + section + ".yml");
                y.save(f);
                YamlConfiguration shop = new YamlConfiguration();
                YamlConfiguration links = YamlConfiguration.loadConfiguration(plugin.shopGui().file());
                links.set("links." + section, null);
                int n = 0;
                for (Entry e : entries) {
                    n++;
                    String p = "pages.page1.items." + n + ".";
                    shop.set(p + "material", e.material.name());
                    shop.set(p + "displayname", e.name);
                    shop.set(p + "name", e.name);
                    shop.set(p + "lore", e.lore);
                    shop.set(p + "buy", e.price);
                    shop.set(p + "sell", -1);
                    shop.set(p + "max-buy", 1);
                    links.set("links." + section + "." + n, e.link);
                }
                shop.save(new File(base, "EconomyShopGUI/shops/" + section + ".yml"));
                links.save(plugin.shopGui().file());
                plugin.shopGui().load();
                return f;
            }
        }
    }
}
