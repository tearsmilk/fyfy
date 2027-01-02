package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** /npc: list and one npc with everything that can be changed. */
final class NpcMenu {

    private static final int PAGE = 28;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    private final NpcModule npcs;
    private final StartyFyPlugin plugin;
    private final NpcCommands commands;

    NpcMenu(NpcModule npcs, StartyFyPlugin plugin, NpcCommands commands) {
        this.npcs = npcs;
        this.plugin = plugin;
        this.commands = commands;
    }

    private static int slot(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    private static Material egg(String type) {
        Material m = type.equals(Npc.PLAYER) ? Material.PLAYER_HEAD : Compat.material(type + "_SPAWN_EGG");
        return m == null ? Material.EGG : m;
    }

    private void pages(Player p, Menu m, int size, int page, java.util.function.IntConsumer go) {
        if (page > 0) {
            m.put(45, plugin.icons().button(p, "common", "previous", Material.ARROW), (x, t) -> go.accept(page - 1));
        }
        if (size > (page + 1) * PAGE) {
            m.put(53, plugin.icons().button(p, "common", "next", Material.ARROW), (x, t) -> go.accept(page + 1));
        }
    }

    void list(Player p, int page) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "npc", 6);
        List<String> names = new ArrayList<>(npcs.names());
        for (int k = 0; k < PAGE && page * PAGE + k < names.size(); k++) {
            Npc n = npcs.get(names.get(page * PAGE + k));
            if (n != null) {
                m.put(slot(k), i.text(new ItemStack(egg(n.type)), p, "npc", "one", "name", n.name, "world", n.world, "type", n.type.toLowerCase(Locale.ROOT)), (x, t) -> edit(p, n));
            }
        }
        m.put(49, i.button(p, "npc", "create", Material.EMERALD), (x, t) -> ask(p, "npc.type-name", line -> {
            if (commands.create(p, line, Npc.PLAYER)) {
                edit(p, npcs.get(line));
            }
        }, () -> list(p, page)));
        pages(p, m, names.size(), page, q -> list(p, q));
        plugin.menus().open(p, m);
    }

    private void ask(Player p, String key, Consumer<String> code, Runnable cancelled) {
        plugin.prompts().ask(p, key, line -> {
            if (line == null || !p.hasPermission("startyfy.npc")) {
                cancelled.run();
            } else {
                code.accept(line);
            }
        });
    }

    /** Runs the same code as a typed command and draws the menu again. */
    private void command(Player p, Npc n, String words) {
        p.performCommand(Brand.command("npc ") + words);
        edit(p, n);
    }

    void edit(Player p, Npc n) {
        if (n == null || npcs.get(n.name) != n) {
            list(p, 0);
            return;
        }
        Icons i = plugin.icons();
        Messages t = plugin.messages();
        Menu m = i.menu(p, "npc-edit", 6, "name", n.name);
        m.put(10, i.text(new ItemStack(egg(n.type)), p, "npc-edit", "type", "type", n.type.toLowerCase(Locale.ROOT)), (x, c) -> types(p, n, 0));
        if (n.isPlayer()) {
            m.put(11, i.button(p, "npc-edit", "skin", Material.LEATHER_CHESTPLATE, "skin", Messages.literal(n.skinName.isEmpty() ? "-" : n.skinName)),
                    (x, c) -> ask(p, "npc.type-skin", line -> commands.skin(p, n, line), () -> edit(p, n)));
        }
        m.put(12, i.button(p, "npc-edit", "text", Material.NAME_TAG, "text", n.lines.isEmpty() ? "-" : String.join("\n", n.lines)),
                (x, c) -> ask(p, "npc.type-text", line -> command(p, n, "text " + n.name + " " + line), () -> edit(p, n)));
        m.put(13, i.button(p, "npc-edit", "look", Material.ENDER_EYE, "value", t.raw(n.looks ? "npc.yes" : "npc.no", "")), (x, c) -> command(p, n, "look " + n.name));
        m.put(14, i.button(p, "npc-edit", "here", Material.ENDER_PEARL), (x, c) -> command(p, n, "here " + n.name));
        m.put(28, i.button(p, "npc-edit", "click", Material.COMMAND_BLOCK, "list", Messages.literal(n.clicks.isEmpty() ? "-" : String.join(", ", n.clicks))), (x, c) -> {
            if (c.isShiftClick() && c.isRightClick()) {
                command(p, n, "click " + n.name + " clear");
            } else {
                ask(p, "npc.type-click", line -> command(p, n, "click " + n.name + " " + line), () -> edit(p, n));
            }
        });
        m.put(29, i.button(p, "npc-edit", "cooldown", Material.CLOCK, "time", t.time(n.cooldown)),
                (x, c) -> ask(p, "npc.type-cooldown", line -> command(p, n, "cooldown " + n.name + " " + line), () -> edit(p, n)));
        m.put(30, i.button(p, "npc-edit", "price", Material.GOLD_INGOT, "price", t.number(n.price)),
                (x, c) -> ask(p, "npc.type-price", line -> command(p, n, "price " + n.name + " " + line), () -> edit(p, n)));
        int[] at = {23, 24, 25, 32, 33, 34};
        for (int k = 0; k < SLOTS.length; k++) {
            EquipmentSlot s = SLOTS[k];
            ItemStack worn = n.gear.get(s);
            ItemStack look = worn == null ? i.button(p, "npc-edit", "gear", Material.LIGHT_GRAY_STAINED_GLASS_PANE) : new ItemStack(worn.getType());
            m.put(at[k], i.text(look, p, "npc-edit", "gear", "slot", t.raw("npc.slot." + s.name().toLowerCase(Locale.ROOT), s.name())), (x, c) -> {
                if (c.isRightClick()) {
                    n.gear(s, null);
                    commands.done(p, n);
                    edit(p, n);
                } else {
                    command(p, n, "gear " + n.name + " " + s.name().toLowerCase(Locale.ROOT));
                }
            });
        }
        m.put(45, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, c) -> list(p, 0));
        m.put(53, i.button(p, "npc-edit", "delete", Material.LAVA_BUCKET), (x, c) -> {
            if (c.isShiftClick()) {
                npcs.remove(n);
                t.send(p, "npc.deleted", "name", n.name);
                list(p, 0);
            } else {
                edit(p, n);
            }
        });
        plugin.menus().open(p, m);
    }

    private void types(Player p, Npc n, int page) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "npc-type", 6, "name", n.name);
        List<String> all = NpcCommands.types();
        for (int k = 0; k < PAGE && page * PAGE + k < all.size(); k++) {
            String type = all.get(page * PAGE + k);
            m.put(slot(k), i.text(new ItemStack(egg(type)), p, "npc-type", "one", "type", type.toLowerCase(Locale.ROOT).replace('_', ' ')), (x, c) -> command(p, n, "type " + n.name + " " + type));
        }
        pages(p, m, all.size(), page, q -> types(p, n, q));
        m.put(49, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, c) -> edit(p, n));
        plugin.menus().open(p, m);
    }
}
