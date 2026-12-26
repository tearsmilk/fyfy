package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Portals of the owner, and the nether and the end of a world. */
final class PortalMenu {

    private static final int PAGE = 28;

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final Portals portals;
    private final PortalCommands commands;

    PortalMenu(WorldsModule worlds, StartyFyPlugin plugin, Portals portals, PortalCommands commands) {
        this.worlds = worlds;
        this.plugin = plugin;
        this.portals = portals;
        this.commands = commands;
    }

    private String onOff(boolean on) {
        return plugin.messages().raw("worlds.value." + (on ? "on" : "off"), "");
    }

    void list(Player p, int page) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "portals", 6);
        List<Portal> all = new ArrayList<>(portals.all().values());
        for (int k = 0; k < PAGE && page * PAGE + k < all.size(); k++) {
            Portal portal = all.get(page * PAGE + k);
            m.put(10 + k / 7 * 9 + k % 7, i.text(new ItemStack(Material.ENDER_EYE), p, "portals", "one", "portal", portal.name, "place", commands.where(portal), "to", commands.goal(portal)),
                    (x, t) -> edit(p, portal.name));
        }
        m.put(49, i.button(p, "portals", "create", Material.EMERALD), (x, t) -> plugin.prompts().ask(p, "portal.type-name", line -> {
            if (line == null) {
                list(p, page);
            } else {
                String name = line.trim().toLowerCase(java.util.Locale.ROOT);
                boolean before = portals.all().containsKey(name);
                commands.create(p, name, null);
                if (!before && portals.all().containsKey(name)) {
                    edit(p, name);
                }
            }
        }));
        if (page > 0) {
            m.put(45, i.button(p, "common", "previous", Material.ARROW), (x, t) -> list(p, page - 1));
        }
        if (all.size() > (page + 1) * PAGE) {
            m.put(53, i.button(p, "common", "next", Material.ARROW), (x, t) -> list(p, page + 1));
        }
        plugin.menus().open(p, m);
    }

    void edit(Player p, String name) {
        Portal portal = portals.all().get(name);
        if (portal == null) {
            list(p, 0);
            return;
        }
        Icons i = plugin.icons();
        Menu m = i.menu(p, "portal", 4, "portal", name);
        m.put(10, i.button(p, "portal", "to", Material.COMPASS, "to", commands.goal(portal)), (x, t) -> ask(p, "portal.type-to", name, line -> commands.set(p, portal, "to", line)));
        m.put(11, i.button(p, "portal", "place", Material.OBSIDIAN, "place", commands.where(portal)), (x, t) -> {
            p.closeInventory();
            commands.set(p, portal, "place", "");
        });
        m.put(12, i.button(p, "portal", "permission", Material.IRON_DOOR, "value", onOff(portal.permission), "portal", name), (x, t) -> {
            commands.set(p, portal, "permission", portal.permission ? "off" : "on");
            edit(p, name);
        });
        m.put(13, i.button(p, "portal", "price", Material.GOLD_INGOT, "value", plugin.messages().number(portal.price)), (x, t) -> ask(p, "portal.type-price", name, line -> commands.set(p, portal, "price", line)));
        m.put(14, i.button(p, "portal", "cooldown", Material.CLOCK, "value", plugin.messages().time(portal.cooldown)), (x, t) -> ask(p, "portal.type-cooldown", name, line -> commands.set(p, portal, "cooldown", line)));
        m.put(15, i.button(p, "portal", "particle", Material.BLAZE_POWDER, "value", portal.look), (x, t) -> {
            int at = Portal.LOOKS.indexOf(portal.look);
            int n = Portal.LOOKS.size();
            commands.set(p, portal, "particle", Portal.LOOKS.get(t.isRightClick() ? (Math.max(at, 0) + n - 1) % n : (at + 1) % n));
            edit(p, name);
        });
        m.put(16, i.button(p, "portal", "go", Material.ENDER_PEARL), (x, t) -> {
            p.closeInventory();
            commands.run(p, "portal", new String[] {"tp", name});
        });
        m.put(27, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        m.put(35, i.button(p, "portal", "delete", Material.LAVA_BUCKET), (x, t) -> {
            if (t.isShiftClick()) {
                commands.run(p, "portal", new String[] {"delete", name});
                list(p, 0);
            }
        });
        plugin.menus().open(p, m);
    }

    private void ask(Player p, String question, String name, Consumer<String> answer) {
        plugin.prompts().ask(p, question, line -> {
            if (line != null) {
                answer.accept(line);
            }
            edit(p, name);
        });
    }

    /** @param back opens what was there before */
    void links(Player p, Realm r, Runnable back) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "world-links", 3, "world", r.alias());
        side(p, r, m, 11, Links.Side.NETHER, Material.NETHERRACK, back);
        side(p, r, m, 15, Links.Side.END, Material.END_STONE, back);
        m.put(18, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> back.run());
        plugin.menus().open(p, m);
    }

    /** A click goes through: by the name, every fitting world, closed. */
    private void side(Player p, Realm r, Menu m, int slot, Links.Side side, Material look, Runnable back) {
        m.put(slot, plugin.icons().button(p, "world-links", side == Links.Side.NETHER ? "nether" : "end", look, "value", commands.pair(r.name, side)), (x, t) -> {
            List<String> all = new ArrayList<>();
            all.add("auto");
            for (String n : new java.util.TreeSet<>(commands.names())) {
                if (portals.passage().view.side(n) == side) {
                    all.add(n);
                }
            }
            all.add(Links.NONE);
            Links.Link l = portals.links().all().get(r.name);
            String now = l == null || l.of(side) == null ? "auto" : l.of(side);
            int at = Math.max(0, all.indexOf(now));
            String next = all.get(t.isRightClick() ? (at + all.size() - 1) % all.size() : (at + 1) % all.size());
            commands.link(p, r, next.equals("auto") || next.equals(Links.NONE) ? null : worlds.get(next), next, side);
            links(p, r, back);
        });
    }
}
