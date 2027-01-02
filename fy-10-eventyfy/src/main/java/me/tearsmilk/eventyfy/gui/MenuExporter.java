package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.hook.Hooks;
import me.tearsmilk.eventyfy.loot.Seeds;
import me.tearsmilk.eventyfy.util.Colors;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Writes a menu with the shop, the teleport and the state as a ready file for other menu plugins. */
final class MenuExporter {

    static final List<String> TARGETS = Arrays.asList("deluxemenus", "chestcommands");
    private static final String COMMAND = "eventmenu";

    private final EventyFyPlugin plugin;
    private final Icons icons;
    private final Shop shop;

    MenuExporter(EventyFyPlugin plugin, Icons icons, Shop shop) {
        this.plugin = plugin;
        this.icons = icons;
        this.shop = shop;
    }

    private static String amp(String text) {
        return Colors.toAmpersand(Messages.format(null, text));
    }

    private static List<String> amp(List<String> lines) {
        List<String> out = new ArrayList<>();
        lines.forEach(l -> out.add(amp(l)));
        return out;
    }

    /** Material, model, colour and shine; a custom item is written as "nexo-id". */
    static void deluxeItem(YamlConfiguration y, String path, String line) {
        String[] words = line.trim().split("\\s+");
        if (Hooks.isCustomRef(words[0])) {
            String[] ref = words[0].split(":", 2);
            y.set(path + "material", ref[0].toLowerCase(Locale.ROOT) + "-" + ref[1]);
        } else {
            y.set(path + "material", Icons.look(line, Material.MAGMA_BLOCK).getType().name());
        }
        for (int i = 1; i < words.length; i++) {
            String low = words[i].toLowerCase(Locale.ROOT);
            if (low.equals("glow")) {
                y.set(path + "enchantments", Collections.singletonList("lure;1"));
                y.set(path + "item_flags", Collections.singletonList("HIDE_ENCHANTS"));
            } else if (low.matches("cmd=\\d{1,9}")) {
                y.set(path + "model_data", Integer.parseInt(low.substring(4)));
            } else if (low.startsWith("model=")) {
                y.set(path + "item_model", words[i].substring(6));
            } else if (low.matches("#[0-9a-f]{6}")) {
                int rgb = Integer.parseInt(low.substring(1), 16);
                y.set(path + "rgb", (rgb >> 16) + ", " + (rgb >> 8 & 255) + ", " + (rgb & 255));
            }
        }
    }

    private void item(YamlConfiguration y, boolean deluxe, String id, int slot, String icon, String name, List<String> lore, String command) {
        if (deluxe) {
            String p = "items." + id + ".";
            deluxeItem(y, p, icon);
            y.set(p + "slot", slot);
            y.set(p + "display_name", name);
            y.set(p + "lore", lore);
            y.set(p + "click_commands", command.isEmpty() ? null : Arrays.asList("[close]", "[player] " + command));
        } else {
            String p = id + ".";
            y.set(p + "MATERIAL", Icons.look(icon, Material.MAGMA_BLOCK).getType().name());
            y.set(p + "POSITION-X", slot % 9 + 1);
            y.set(p + "POSITION-Y", slot / 9 + 1);
            y.set(p + "NAME", name);
            y.set(p + "LORE", lore);
            y.set(p + "ACTIONS", command.isEmpty() ? null : Collections.singletonList(command));
        }
    }

    File export(String target) throws IOException {
        boolean deluxe = target.equals("deluxemenus");
        List<Seeds.Seed> seeds = new ArrayList<>();
        List<EventType> events = shop.events();
        if (events.size() > 1 && shop.random(null) != null) {
            seeds.add(shop.random(null));
        }
        for (EventType e : events) {
            if (shop.random(e) != null) {
                seeds.add(shop.random(e));
            }
            seeds.addAll(shop.seeds(e));
        }
        if (seeds.size() > 36) {
            seeds = seeds.subList(0, 36);
        }
        int size = 9 + Math.max(9, (seeds.size() + 8) / 9 * 9);
        String title = amp(plugin.messages().raw("gui.main.title", "EventyFy"));
        YamlConfiguration y = new YamlConfiguration();
        if (deluxe) {
            y.set("menu_title", title);
            y.set("open_command", Collections.singletonList(COMMAND));
            y.set("size", size);
            y.set("update_interval", 1);
        } else {
            y.set("menu-settings.name", title);
            y.set("menu-settings.rows", size / 9);
            y.set("menu-settings.commands", Collections.singletonList(COMMAND));
        }
        item(y, deluxe, "state", 4, icons.line("main", "quiet", "CLOCK"), amp(plugin.messages().raw("gui.export.state", "")),
                Collections.singletonList("&f%eventyfy_state%"), "eventyfy:event tp");
        item(y, deluxe, "top", 6, icons.line("main", "top", "GOLDEN_HELMET"), amp(plugin.messages().raw("gui.main.top.name", "")),
                Collections.singletonList("&e1. &f%eventyfy_top_loot_1_name% &7- &f%eventyfy_top_loot_1_value%"), "eventyfy:event top loot");
        item(y, deluxe, "rewards", 2, icons.line("main", "rewards", "CHEST"), amp(plugin.messages().raw("gui.main.rewards.name", "")),
                Collections.singletonList("&f%eventyfy_rewards%"), "eventyfy:event rewards");
        int slot = 9;
        for (Seeds.Seed s : seeds) {
            EventType e = shop.event(s);
            String look = Menus.menu("shop", e);
            List<String> lore = new ArrayList<>(s.kind != null ? s.kind.lore : plugin.messages().rawList("gui." + (e == null ? "shop.both" : look + ".any") + ".about"));
            lore.add(plugin.messages().raw("shop.price-line", "{price}").replace("{price}", shop.price(s)));
            item(y, deluxe, "seed_" + s.id, slot++, s.kind != null ? s.kind.icon : e == null ? icons.line("shop", "both", "FIREWORK_ROCKET") : icons.line(look, "random", "FIRE_CHARGE"),
                    amp(shop.name(s)), amp(lore), "eventyfy:event buy " + s.id);
        }
        File f = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus/" : "ChestCommands/menu/") + "eventyfy.yml");
        y.save(f);
        return f;
    }
}
