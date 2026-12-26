package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** /holo: list, and the lines of one hologram as items. */
final class HoloMenu {

    private static final int PAGE = 28;

    private final HoloModule holos;
    private final StartyFyPlugin plugin;
    private final HoloCommands commands;

    HoloMenu(HoloModule holos, StartyFyPlugin plugin, HoloCommands commands) {
        this.holos = holos;
        this.plugin = plugin;
        this.commands = commands;
    }

    private static int slot(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    void list(Player p, int page) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "holo", 6);
        List<String> names = new ArrayList<>(holos.names());
        for (int n = 0; n < PAGE && page * PAGE + n < names.size(); n++) {
            Holo h = holos.get(names.get(page * PAGE + n));
            if (h != null) {
                List<String> first = h.page(0);
                m.put(slot(n), i.button(p, "holo", "one", Material.NAME_TAG, "name", h.name, "world", h.worldName(), "pages", String.valueOf(h.pages()),
                        "text", Messages.literal(first.isEmpty() ? "-" : first.get(0))), (x, t) -> edit(p, h, 0));
            }
        }
        m.put(49, i.button(p, "holo", "create", Material.EMERALD), (x, t) -> plugin.prompts().ask(p, "holo.type-name", line -> {
            if (line == null || !p.hasPermission("startyfy.holo")) {
                list(p, page);
            } else if (commands.create(p, line, null)) {
                edit(p, holos.get(line), 0);
            }
        }));
        if (page > 0) {
            m.put(45, i.button(p, "common", "previous", Material.ARROW), (x, t) -> list(p, page - 1));
        }
        if (names.size() > (page + 1) * PAGE) {
            m.put(53, i.button(p, "common", "next", Material.ARROW), (x, t) -> list(p, page + 1));
        }
        plugin.menus().open(p, m);
    }

    private void lines(Player p, Holo h, int page, List<String> lines) {
        if (!h.page(page, lines)) {
            plugin.messages().send(p, "holo.full");
        }
        holos.save();
        edit(p, h, page);
    }

    void edit(Player p, Holo h, int page) {
        if (h == null || holos.get(h.name) != h) {
            list(p, 0);
            return;
        }
        Icons i = plugin.icons();
        Menu m = i.menu(p, "holo-edit", 6, "name", h.name, "page", String.valueOf(page + 1), "pages", String.valueOf(h.pages()));
        List<String> lines = h.page(page);
        for (int n = 0; n < lines.size() && n < PAGE; n++) {
            int at = n;
            String l = lines.get(n);
            boolean item = l.startsWith(Holo.ITEM);
            ItemStack look = i.text(item ? Icons.look(l.substring(Holo.ITEM.length()).trim(), Material.STONE) : Icons.look(i.line("holo-edit", "line", "PAPER"), Material.PAPER),
                    p, "holo-edit", "line", "number", String.valueOf(n + 1), "text", l.isEmpty() ? "-" : item ? Messages.literal(l) : l);
            m.put(slot(n), look, (x, click) -> {
                List<String> now = h.page(page);
                if (at >= now.size()) {
                    edit(p, h, page);
                } else if (click.isShiftClick()) {
                    int to = at + (click.isRightClick() ? 1 : -1);
                    if (to >= 0 && to < now.size()) {
                        Collections.swap(now, at, to);
                    }
                    lines(p, h, page, now);
                } else if (click.isRightClick()) {
                    now.remove(at);
                    lines(p, h, page, now);
                } else {
                    plugin.prompts().ask(p, "holo.type-line", line -> {
                        List<String> then = h.page(page);
                        if (line != null && at < then.size() && p.hasPermission("startyfy.holo")) {
                            then.set(at, line);
                            h.page(page, then);
                            holos.save();
                        }
                        edit(p, h, page);
                    });
                }
            });
        }
        m.put(45, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        m.put(46, i.button(p, "holo-edit", "add", Material.EMERALD), (x, t) -> plugin.prompts().ask(p, "holo.type-line", line -> {
            if (line != null && p.hasPermission("startyfy.holo")) {
                List<String> now = h.page(page);
                now.add(line);
                h.page(page, now);
                holos.save();
            }
            edit(p, h, page);
        }));
        m.put(47, i.button(p, "holo-edit", "item", Material.DIAMOND_SWORD), (x, t) -> {
            Material hand = p.getInventory().getItemInMainHand().getType();
            List<String> now = h.page(page);
            if (hand != Material.AIR) {
                now.add(Holo.ITEM + " " + hand.name());
            }
            lines(p, h, page, now);
        });
        m.put(48, i.button(p, "holo-edit", "here", Material.ENDER_PEARL), (x, t) -> {
            p.closeInventory();
            p.performCommand(Brand.command("holo here ") + h.name);
        });
        m.put(49, i.button(p, "holo-edit", "options", Material.COMPARATOR, "clicks", Messages.literal(h.clicks().isEmpty() ? "-" : String.join(", ", h.clicks())), "name", h.name), null);
        m.put(50, i.button(p, "holo-edit", "add-page", Material.BOOK), (x, t) -> {
            boolean ok = h.page(h.pages(), Collections.singletonList(commands.firstLine(h.name)));
            holos.save();
            edit(p, h, ok ? h.pages() - 1 : page);
        });
        if (h.pages() > 1) {
            m.put(51, i.button(p, "holo-edit", "next-page", Material.ARROW), (x, t) -> edit(p, h, (page + 1) % h.pages()));
            m.put(52, i.button(p, "holo-edit", "remove-page", Material.SHEARS), (x, t) -> {
                h.removePage(page);
                holos.save();
                edit(p, h, 0);
            });
        }
        m.put(53, i.button(p, "holo-edit", "delete", Material.LAVA_BUCKET), (x, t) -> {
            if (t.isShiftClick()) {
                holos.remove(h);
                plugin.messages().send(p, "holo.deleted", "name", h.name);
                list(p, 0);
            } else {
                edit(p, h, page);
            }
        });
        plugin.menus().open(p, m);
    }
}
