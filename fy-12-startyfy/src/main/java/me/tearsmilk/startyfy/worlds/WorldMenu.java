package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/** /world: the list, one world, its game rules, a new world. */
final class WorldMenu {

    private static final int PAGE = 28;

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final WorldCommands commands;

    WorldMenu(WorldsModule worlds, StartyFyPlugin plugin, WorldCommands commands) {
        this.worlds = worlds;
        this.plugin = plugin;
        this.commands = commands;
    }

    private static int slot(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    private static Material material(String name) {
        Material m = Compat.material(name);
        return m == null || !m.isItem() ? Material.PAPER : m;
    }

    /** A change on the global thread, then the menu again on the thread of the player. */
    private void change(Player p, Runnable then, Change change) {
        if (!WorldCommands.admin(p)) {
            return;
        }
        plugin.sched().global(() -> {
            try {
                worlds.fresh();
                change.run();
            } catch (IOException | RuntimeException e) {
                plugin.trouble("/world", e);
            }
            plugin.sched().entityLater(p, then, 2L);
        });
    }

    private interface Change {
        void run() throws IOException;
    }

    private void pages(Player p, Menu m, int size, int page, IntConsumer go) {
        if (page > 0) {
            m.put(45, plugin.icons().button(p, "common", "previous", Material.ARROW), (x, t) -> go.accept(page - 1));
        }
        if (size > (page + 1) * PAGE) {
            m.put(53, plugin.icons().button(p, "common", "next", Material.ARROW), (x, t) -> go.accept(page + 1));
        }
    }

    void list(Player p, int page) {
        Icons i = plugin.icons();
        boolean admin = WorldCommands.admin(p);
        Menu m = i.menu(p, "world", 6);
        List<Realm> all = commands.visible(admin);
        for (int k = 0; k < PAGE && page * PAGE + k < all.size(); k++) {
            Realm r = all.get(page * PAGE + k);
            World w = worlds.world(r);
            String icon = r.get(Setting.ICON);
            Material look = icon != null ? material(icon) : r.kind != null ? material(r.kind.icon)
                    : w == null || w.getEnvironment() == World.Environment.NORMAL ? Material.GRASS_BLOCK : w.getEnvironment() == World.Environment.NETHER ? Material.NETHERRACK : Material.END_STONE;
            double price = worlds.price(p, r);
            m.put(slot(k), i.text(new ItemStack(look), p, "world", "one", "world", r.alias(), "name", r.name, "state", commands.state(r), "kind", commands.kind(r),
                    "players", String.valueOf(worlds.players(r).size()), "price", price > 0 ? plugin.messages().raw("gui.world.price", "").replace("{price}", plugin.messages().number(price)) : "",
                    "edit", admin ? plugin.messages().raw("gui.world.edit", "") : ""), (x, t) -> {
                if (admin && t.isRightClick()) {
                    edit(p, r);
                } else if (worlds.world(r) == null) {
                    plugin.messages().send(p, worlds.folia() ? "worlds.after-restart" : "worlds.not-loaded", "world", r.alias());
                } else {
                    p.closeInventory();
                    worlds.go(p, r, worlds.spawn(r));
                }
            });
        }
        if (admin) {
            m.put(48, i.button(p, "world", "portals", Material.ENDER_EYE), (x, t) -> worlds.portals().commands().menu().list(p, 0));
            m.put(49, i.button(p, "world", "create", Material.EMERALD, "restart", worlds.folia() ? plugin.messages().raw("gui.world.restart", "") : ""), (x, t) -> create(p));
        }
        pages(p, m, all.size(), page, q -> list(p, q));
        plugin.menus().open(p, m);
    }

    private void create(Player p) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "world-new", 3);
        for (Kind k : Kind.values()) {
            m.put(10 + k.ordinal(), i.text(new ItemStack(material(k.icon)), p, "world-new", "kind", "kind", plugin.messages().raw("worlds.kind." + k.id(), k.id())),
                    (x, t) -> plugin.prompts().ask(p, "worlds.type-name", line -> {
                        if (line == null) {
                            create(p);
                        } else {
                            change(p, () -> { }, () -> commands.create(p, line, k, null, null));
                        }
                    }));
        }
        m.put(18, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        plugin.menus().open(p, m);
    }

    void edit(Player p, Realm r) {
        Icons i = plugin.icons();
        World w = worlds.world(r);
        Menu m = i.menu(p, "world-edit", 6, "world", r.alias(), "name", r.name);
        for (Setting s : Setting.values()) {
            String v = r.get(s);
            m.put(slot(s.ordinal()), i.text(new ItemStack(material(s.icon)), p, "world-edit", "setting", "setting", plugin.messages().raw("worlds.name." + s.id(), s.id()),
                    "value", v == null ? plugin.messages().raw("worlds.unset", "-") : s.choices.isEmpty() ? s == Setting.ALIAS ? v : Messages.literal(v) : plugin.messages().raw("worlds.value." + v, v),
                    "hint", commands.hint(s), "click", plugin.messages().raw(s.choices.isEmpty() ? "gui.world-edit.click-type" : "gui.world-edit.click-turn", "")), (x, t) -> {
                if (t.isShiftClick()) {
                    change(p, () -> edit(p, r), () -> commands.set(p, r, s.id(), "none"));
                } else if (!s.choices.isEmpty()) {
                    int at = s.choices.indexOf(String.valueOf(r.get(s)));
                    String next = s.choices.get(t.isRightClick() ? (Math.max(at, 0) + s.choices.size() - 1) % s.choices.size() : (at + 1) % s.choices.size());
                    change(p, () -> edit(p, r), () -> commands.set(p, r, s.id(), next));
                } else {
                    plugin.prompts().ask(p, "worlds.type-value", line -> {
                        if (line == null) {
                            edit(p, r);
                        } else {
                            change(p, () -> edit(p, r), () -> commands.set(p, r, s.id(), line));
                        }
                    }, "setting", plugin.messages().raw("worlds.name." + s.id(), s.id()), "hint", commands.hint(s));
                }
            });
        }
        m.put(45, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        if (w != null) {
            m.put(48, i.button(p, "world-edit", "rules", Material.BOOK), (x, t) -> rules(p, r, 0));
            m.put(49, i.button(p, "world-edit", "spawn", Material.COMPASS), (x, t) -> {
                p.closeInventory();
                p.performCommand(Brand.command("world setspawn ") + r.name);
            });
            m.put(50, i.button(p, "world-edit", "go", Material.ENDER_PEARL), (x, t) -> {
                p.closeInventory();
                worlds.go(p, r, worlds.spawn(r));
            });
        }
        if (worlds.portals().passage().side(r) == Links.Side.NORMAL) {
            m.put(51, i.button(p, "world-edit", "links", Material.OBSIDIAN), (x, t) -> worlds.portals().commands().menu().links(p, r, () -> edit(p, r)));
        }
        if (r.kind != null) {
            m.put(53, i.button(p, "world-edit", "delete", Material.LAVA_BUCKET), (x, t) -> {
                p.closeInventory();
                p.performCommand(Brand.command("world delete ") + r.name);
            });
        }
        plugin.menus().open(p, m);
    }

    private void rules(Player p, Realm r, int page) {
        World w = worlds.world(r);
        if (w == null) {
            list(p, 0);
            return;
        }
        Icons i = plugin.icons();
        Menu m = i.menu(p, "world-rules", 6, "world", r.alias());
        String[] all = w.getGameRules();
        Arrays.sort(all);
        for (int k = 0; k < PAGE && page * PAGE + k < all.length; k++) {
            String rule = all[page * PAGE + k];
            String v = String.valueOf(w.getGameRuleValue(rule));
            boolean flag = v.equals("true") || v.equals("false");
            String about = null;
            for (String name : Rules.names(rule)) {
                about = about == null ? plugin.messages().raw("rule." + name, null) : about;
            }
            m.put(slot(k), i.text(new ItemStack(!flag ? Material.LIGHT_BLUE_DYE : v.equals("true") ? Material.LIME_DYE : Material.GRAY_DYE), p, "world-rules", "one",
                    "rule", rule.replaceFirst("^minecraft:", ""), "about", about == null ? "" : about, "value", flag ? plugin.messages().raw("worlds.value." + (v.equals("true") ? "on" : "off"), v) : v), (x, t) -> {
                if (flag) {
                    change(p, () -> rules(p, r, page), () -> commands.rule(p, r, rule, v.equals("true") ? "false" : "true"));
                } else {
                    plugin.prompts().ask(p, "worlds.type-value", line -> {
                        if (line == null) {
                            rules(p, r, page);
                        } else {
                            change(p, () -> rules(p, r, page), () -> commands.rule(p, r, rule, line));
                        }
                    }, "setting", rule, "hint", "0, 1, 2...");
                }
            });
        }
        pages(p, m, all.length, page, q -> rules(p, r, q));
        m.put(49, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> edit(p, r));
        plugin.menus().open(p, m);
    }
}
