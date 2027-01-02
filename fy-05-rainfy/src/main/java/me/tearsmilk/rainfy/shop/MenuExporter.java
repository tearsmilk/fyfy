package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.hook.Hooks;
import me.tearsmilk.rainfy.util.Colors;
import me.tearsmilk.rainfy.util.ItemSpec;
import me.tearsmilk.rainfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Writes the shop as a ready file for other menu plugins. */
public final class MenuExporter {

    public enum Target { DELUXEMENUS, CHESTCOMMANDS, ECONOMYSHOPGUI }

    private static final String SECTION = "RainFy";

    private final RainFyPlugin plugin;
    private final Purchases purchases;
    private final ShopGui gui;
    private final ShopGuiHook shopGui;

    MenuExporter(RainFyPlugin plugin, Purchases purchases, ShopGui gui, ShopGuiHook shopGui) {
        this.plugin = plugin;
        this.purchases = purchases;
        this.gui = gui;
        this.shopGui = shopGui;
    }

    private static String amp(String text) {
        return Colors.toAmpersand(Messages.format(null, text));
    }

    /** @return the written file */
    public File export(Target target) throws IOException {
        List<Rain> rains = purchases.sold();
        String title = amp(plugin.messages().plain("shop.title"));
        File base = new File(plugin.getDataFolder(), "export");
        YamlConfiguration y = new YamlConfiguration();
        if (target == Target.ECONOMYSHOPGUI) {
            return shopGui(base, title, rains, y);
        }
        ShopLayout layout = ShopLayout.of(gui.look(), rains.size());
        if (rains.size() > layout.perPage) {
            plugin.getLogger().warning("export: only the first " + layout.perPage + " rains fit into one menu");
            rains = rains.subList(0, layout.perPage);
        }
        boolean deluxe = target == Target.DELUXEMENUS;
        if (deluxe) {
            y.set("menu_title", title);
            y.set("open_command", Collections.singletonList("rainshop"));
            y.set("size", layout.size);
        } else {
            y.set("menu-settings.name", title);
            y.set("menu-settings.rows", layout.size / 9);
            y.set("menu-settings.commands", Collections.singletonList("rainshop"));
        }
        // With PlaceholderAPI the price stays up to date in the other menu.
        boolean live = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        frame(y, layout, deluxe);
        if (live) {
            int slot = layout.slot("last+4");
            String balance = amp(plugin.messages().plain("shop.buttons.balance.name").replace("{balance}", "%rainfy_balance%"));
            if (deluxe) {
                y.set("items.rainfy_balance.material", "head-%player_name%");
                y.set("items.rainfy_balance.slot", slot);
                y.set("items.rainfy_balance.display_name", balance);
            } else {
                icon(y, "rainfy_balance", "SUNFLOWER", slot, balance);
            }
        }
        int[] slots = layout.slots(rains.size());
        int n = 0;
        for (Rain r : rains) {
            int slot = slots[n++];
            String p = deluxe ? "items." + r.id + "." : r.id + ".";
            List<String> lore = lore(r, live);
            if (deluxe) {
                deluxeItem(y, p, r.icon);
                y.set(p + "slot", slot);
                y.set(p + "display_name", amp(r.name));
                y.set(p + "lore", lore);
                y.set(p + "click_commands", Collections.singletonList("[player] rain buy " + r.id));
            } else {
                icon(y, r.id, material(r), slot, amp(r.name));
                y.set(p + "LORE", lore);
                y.set(p + "ACTIONS", Collections.singletonList("rain buy " + r.id));
            }
        }
        File file = new File(base, (deluxe ? "DeluxeMenus/gui_menus" : "ChestCommands/menu") + "/rainfy_shop.yml");
        y.save(file);
        return file;
    }

    /** The coloured border of the own menu. */
    private void frame(YamlConfiguration y, ShopLayout layout, boolean deluxe) {
        if (!gui.look().sub("frame").bool("enabled", true)) {
            return;
        }
        for (String key : new String[] {"frame", "corner"}) {
            ItemSpec spec = ItemSpec.of(gui.look().raw(key), key.equals("corner") ? "BLUE_STAINED_GLASS_PANE" : "LIGHT_BLUE_STAINED_GLASS_PANE");
            List<Integer> slots = new ArrayList<>();
            for (int slot = 0; slot < layout.size; slot++) {
                if (layout.frame(slot) && layout.corner(slot) == key.equals("corner")) {
                    slots.add(slot);
                    if (!deluxe) { // it knows no items with several slots
                        icon(y, "rainfy_" + key + "_" + slot, spec.create(null).getType().name(), slot, "&r");
                    }
                }
            }
            if (deluxe) {
                String p = "items.rainfy_" + key + ".";
                deluxeItem(y, p, spec);
                y.set(p + "slots", slots);
                y.set(p + "priority", 9); // everything else in the same slot is above it
                y.set(p + "display_name", "&r");
            }
        }
    }

    private static void icon(YamlConfiguration y, String id, String material, int slot, String name) {
        y.set(id + ".MATERIAL", material);
        y.set(id + ".POSITION-X", slot % 9 + 1);
        y.set(id + ".POSITION-Y", slot / 9 + 1);
        y.set(id + ".NAME", name);
    }

    private List<String> lore(Rain rain, boolean live) {
        List<String> out = new ArrayList<>();
        for (String line : gui.lore(rain, null, live ? "%rainfy_price_" + rain.id + "%" : purchases.price(rain), null,
                plugin.messages().plain("shop.action.buy"))) {
            out.add(amp(line));
        }
        return out;
    }

    private static String material(Rain r) {
        return r.icon.create(null).getType().name();
    }

    private static void deluxeItem(YamlConfiguration y, String path, ItemSpec icon) {
        y.set(path + "material", deluxeMaterial(icon));
        if (Hooks.isCustomRef(icon.item)) {
            return; // the item plugin gives the look
        }
        if (icon.customModelData > 0) {
            y.set(path + "model_data", icon.customModelData);
        }
        if (!icon.itemModel.isEmpty()) {
            y.set(path + "item_model", icon.itemModel);
        }
    }

    /** DeluxeMenus writes custom items as "nexo-id". */
    private static String deluxeMaterial(ItemSpec icon) {
        String[] ref = icon.item.split(":", 2);
        return Hooks.isCustomRef(icon.item) ? ref[0].toLowerCase(Locale.ROOT) + "-" + ref[1] : icon.create(null).getType().name();
    }

    private File shopGui(File base, String title, List<Rain> rains, YamlConfiguration section) throws IOException {
        section.set("enable", true);
        section.set("title", title);
        section.set("hidden", false);
        section.set("sub-section", false);
        section.set("display-item", false);
        section.set("item.material", "WATER_BUCKET");
        section.set("item.displayname", title);
        section.set("item.name", title);
        File file = new File(base, "EconomyShopGUI/sections/" + SECTION + ".yml");
        section.save(file);
        YamlConfiguration shop = new YamlConfiguration();
        YamlConfiguration links = new YamlConfiguration();
        links.options().header("Written by /rain export economyshopgui: number of the shop item -> rain. Do not edit.");
        int n = 0;
        for (Rain r : rains) {
            String p = "pages.page" + (n / 45 + 1) + ".items." + ++n + ".";
            shop.set(p + "material", material(r));
            shop.set(p + "displayname", amp(r.name));
            shop.set(p + "name", amp(r.name));
            shop.set(p + "lore", lore(r, false));
            shop.set(p + "buy", Math.max(0.01, purchases.price(plugin.economy().resolve(r.currency), r)));
            shop.set(p + "sell", -1);
            shop.set(p + "max-buy", 1);
            links.set("links." + SECTION + "." + n, r.id);
        }
        shop.save(new File(base, "EconomyShopGUI/shops/" + SECTION + ".yml"));
        links.save(shopGui.file());
        shopGui.load();
        return file;
    }
}
