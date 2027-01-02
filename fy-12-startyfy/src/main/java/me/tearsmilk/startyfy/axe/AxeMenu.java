package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** /axe: the usual actions as buttons. */
final class AxeMenu {

    private final AxeModule axe;
    private final StartyFyPlugin plugin;
    private final AxeCommands commands;

    AxeMenu(AxeModule axe, StartyFyPlugin plugin, AxeCommands commands) {
        this.axe = axe;
        this.plugin = plugin;
        this.commands = commands;
    }

    void open(Player p) {
        Icons icons = plugin.icons();
        Menu m = icons.menu(p, "axe", 6);
        Messages t = plugin.messages();
        Box box = axe.selections().box(p);
        Session s = axe.session(p);
        Clip c = s.clip;
        m.put(4, icons.button(p, "axe", "selection", Material.STRUCTURE_VOID, "text", box == null ? t.raw("axe.menu-none", "") : t.raw("select.size", "")
                        .replace("{width}", "" + (box == null ? 0 : box.width())).replace("{height}", "" + (box == null ? 0 : box.height()))
                        .replace("{length}", "" + (box == null ? 0 : box.length())).replace("{count}", box == null ? "" : t.number(box.volume())),
                "copy", c == null ? t.raw("axe.menu-none", "") : c.width + "x" + c.height + "x" + c.length, "limit", t.number(axe.limit(p))), null);
        button(m, p, 10, "wand", Material.WOODEN_AXE, "/wand", false);
        button(m, p, 11, "pos1", Material.LIME_DYE, "/pos1", true);
        button(m, p, 12, "pos2", Material.RED_DYE, "/pos2", true);
        button(m, p, 13, "vert", Material.LADDER, "/expand vert", true);
        button(m, p, 14, "size", Material.PAPER, "/distr", false);
        button(m, p, 15, "undo", Material.ARROW, "/undo", true);
        button(m, p, 16, "redo", Material.SPECTRAL_ARROW, "/redo", true);
        button(m, p, 19, "set", Material.BRICKS, "/set hand", true);
        button(m, p, 20, "clear", Material.BARRIER, "/set air", true);
        button(m, p, 21, "walls", Material.STONE_BRICK_WALL, "/walls hand", true);
        button(m, p, 22, "hollow", Material.GLASS, "/hollow", true);
        button(m, p, 23, "smooth", Material.SNOWBALL, "/smooth 2", true);
        button(m, p, 24, "naturalize", Material.GRASS_BLOCK, "/naturalize", true);
        button(m, p, 25, "drain", Material.BUCKET, "/drain 10", true);
        button(m, p, 28, "copy", Material.SHEARS, "/copy", true);
        button(m, p, 29, "cut", Material.IRON_SWORD, "/cut", true);
        button(m, p, 30, "paste", Material.SLIME_BALL, "/paste", true);
        button(m, p, 31, "rotate", Material.COMPASS, "/rotate 90", true);
        button(m, p, 32, "flip", Material.ITEM_FRAME, "/flip", true);
        button(m, p, 33, "stack", Material.PISTON, "/stack 1", true);
        button(m, p, 34, "cancel", Material.REDSTONE_BLOCK, "/cancel", true);
        if (p.hasPermission("startyfy.axe.brush")) {
            button(m, p, 38, "brush", Material.BLAZE_ROD, "/brush sphere stone 3", false);
            button(m, p, 39, "brush-smooth", Material.STICK, "/brush smooth 4", false);
        }
        if (p.hasPermission("startyfy.axe.schem")) {
            m.put(41, icons.button(p, "axe", "schem", Material.CHEST), (pl, type) -> schematics(pl, 0));
        }
        m.put(42, icons.button(p, "axe", "help", Material.BOOK), (pl, type) -> {
            pl.closeInventory();
            pl.performCommand("starty help axe");
        });
        plugin.menus().open(p, m);
    }

    /** @param stay draw the menu again after it */
    private void button(Menu m, Player p, int slot, String name, Material look, String command, boolean stay) {
        m.put(slot, plugin.icons().button(p, "axe", name, look), (pl, type) -> {
            pl.closeInventory();
            pl.performCommand(Brand.command("") + command);
            if (stay) {
                plugin.sched().entityLater(pl, () -> open(pl), 2L);
            }
        });
    }

    private void schematics(Player p, int page) {
        Icons icons = plugin.icons();
        Menu m = icons.menu(p, "axe-schem", 6);
        List<String> names = commands.files().names();
        for (int i = 0; i < 28 && page * 28 + i < names.size(); i++) {
            String n = names.get(page * 28 + i);
            m.put(10 + i / 7 * 9 + i % 7, icons.button(p, "axe-schem", "file", Material.FILLED_MAP, "name", n), (pl, type) -> {
                pl.closeInventory();
                pl.performCommand(Brand.command("/schem load ") + n);
            });
        }
        if (page > 0) {
            m.put(45, icons.button(p, "common", "previous", Material.ARROW), (pl, type) -> schematics(pl, page - 1));
        }
        if (names.size() > (page + 1) * 28) {
            m.put(53, icons.button(p, "common", "next", Material.ARROW), (pl, type) -> schematics(pl, page + 1));
        }
        m.put(49, icons.button(p, "common", "back", Material.ARROW), (pl, type) -> open(pl));
        plugin.menus().open(p, m);
    }
}
