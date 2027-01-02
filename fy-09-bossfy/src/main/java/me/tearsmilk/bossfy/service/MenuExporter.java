package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.gui.Icons;
import me.tearsmilk.bossfy.hook.Hooks;
import me.tearsmilk.bossfy.util.Colors;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Writes the core shop as ready files for other menu plugins. A big list becomes several files, one per theme. */
final class MenuExporter {

    static final List<String> TARGETS = Arrays.asList("deluxemenus", "chestcommands");

    private final BossFyPlugin plugin;
    private final ServiceModule service;
    private final Icons icons;

    MenuExporter(BossFyPlugin plugin, ServiceModule service, Icons icons) {
        this.plugin = plugin;
        this.service = service;
        this.icons = icons;
    }

    private static String amp(String text) {
        return Colors.toAmpersand(Messages.format(null, text));
    }

    /** @return the files */
    List<File> export(String target) throws IOException {
        List<File> out = new ArrayList<>();
        List<Cores.Core> common = new ArrayList<>();
        for (Cores.Core c : service.cores().all()) {
            if (c.boss == null && c.sold) {
                common.add(c);
            }
        }
        out.add(write(target, "bossfy", "bosscores", common));
        for (String theme : plugin.bosses().themes().keySet()) {
            List<Cores.Core> of = new ArrayList<>();
            for (Cores.Core c : service.cores().all()) {
                if (c.boss != null && c.sold && c.boss.theme.equals(theme)) {
                    of.add(c);
                }
            }
            if (!of.isEmpty()) {
                out.add(write(target, "bossfy_" + theme, "bosscores_" + theme, of));
            }
        }
        return out;
    }

    /** The same line the own shop uses. */
    private String icon(Cores.Core c) {
        if (c.boss != null) {
            return c.boss.icon;
        }
        if (c.theme == null) {
            return icons.line("shop", "random", "ENDER_EYE");
        }
        if (icons.theme(c.theme) != null) {
            return icons.theme(c.theme);
        }
        return plugin.bosses().all().stream().filter(b -> b.theme.equals(c.theme)).map(b -> b.icon).findFirst().orElse("NETHER_STAR");
    }

    private static String material(String line) {
        return Loot.icon(line, "NETHER_STAR").getType().name();
    }

    /** Material, model, colour and shine; a custom item is written as "nexo-id". */
    static void deluxeItem(YamlConfiguration y, String path, String line) {
        String[] words = line.trim().split("\\s+");
        if (Hooks.isCustomRef(words[0])) {
            String[] ref = words[0].split(":", 2);
            y.set(path + "material", ref[0].toLowerCase(Locale.ROOT) + "-" + ref[1]);
        } else {
            y.set(path + "material", material(line));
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

    private File write(String target, String file, String command, List<Cores.Core> cores) throws IOException {
        boolean deluxe = target.equals("deluxemenus");
        int size = Math.min(54, Math.max(9, (cores.size() + 8) / 9 * 9));
        String title = amp(plugin.messages().raw("gui.shop.title", "BossFy"));
        YamlConfiguration y = new YamlConfiguration();
        if (deluxe) {
            y.set("menu_title", title);
            y.set("open_command", Collections.singletonList(command));
            y.set("size", size);
        } else {
            y.set("menu-settings.name", title);
            y.set("menu-settings.rows", size / 9);
            y.set("menu-settings.commands", Collections.singletonList(command));
        }
        int slot = 0;
        for (Cores.Core c : cores) {
            if (slot >= size) {
                break;
            }
            String icon = icon(c);
            List<String> lore = new ArrayList<>();
            if (c.boss != null) {
                c.boss.description.forEach(d -> lore.add(amp("&7" + d)));
            }
            lore.add(amp(plugin.messages().raw("shop.price-line", "{price}").replace("{price}", service.shop().price(c))));
            String buy = "boss buy " + c.id.replace(':', '_');
            String p = "items.core" + slot + ".";
            if (deluxe) {
                deluxeItem(y, p, icon);
                y.set(p + "slot", slot);
                y.set(p + "display_name", amp(service.cores().name(c)));
                y.set(p + "lore", lore);
                y.set(p + "click_commands", Collections.singletonList("[player] " + buy));
            } else {
                p = "core" + slot + ".";
                y.set(p + "MATERIAL", material(icon));
                y.set(p + "POSITION-X", slot % 9 + 1);
                y.set(p + "POSITION-Y", slot / 9 + 1);
                y.set(p + "NAME", amp(service.cores().name(c)));
                y.set(p + "LORE", lore);
                y.set(p + "ACTIONS", Collections.singletonList(buy));
            }
            slot++;
        }
        File f = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus/" : "ChestCommands/menu/") + file + ".yml");
        y.save(f);
        return f;
    }
}
