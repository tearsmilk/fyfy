package me.tearsmilk.clanfy.gui;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Clans;
import me.tearsmilk.clanfy.core.Rules;
import me.tearsmilk.clanfy.core.Shown;
import me.tearsmilk.clanfy.play.Armor;
import me.tearsmilk.clanfy.util.Colors;
import me.tearsmilk.clanfy.util.Texts;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;

/** All menus of /clan. What a click does is checked again by {@link Clans}. */
public final class ClanMenus {

    private final ClanFyPlugin plugin;

    public ClanMenus(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Icons icons() {
        return plugin.icons();
    }

    private void button(Menu m, Player p, String menu, String name, Material item, Menu.Click click, String... values) {
        m.put(icons().slot(menu, name, -1), icons().button(p, menu, name, item, values), click);
    }

    private String line(String path, String... values) {
        return icons().line("gui." + path, values);
    }

    /** What he can do, or who can. */
    private String action(Player p, Rules.Right right, String path) {
        return plugin.clans().may(p.getUniqueId(), right) ? line(path) : closed(right);
    }

    private String closed(Rules.Right right) {
        return line(plugin.rules().may(Clan.Role.DEPUTY, right) ? "lines.deputy-only" : "lines.leader-only");
    }

    /** A menu about his own clan. When he has none any more it closes. */
    private void own(Player viewer, String menu, int rows, BiConsumer<Menu, Clan> draw) {
        Clan first = plugin.book().of(viewer.getUniqueId());
        if (first == null) {
            start(viewer);
            return;
        }
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, menu, "clan", first.name()), rows, true, m -> {
            Clan c = plugin.book().of(viewer.getUniqueId());
            if (c == null || c.id() != first.id()) {
                plugin.sched().entity(viewer, viewer::closeInventory);
                return;
            }
            icons().frame(m, viewer);
            draw.accept(m, c);
        }));
    }

    /** /clan */
    public void open(Player p) {
        own(p, "main", 6, (m, c) -> main(m, p, c));
    }

    // ---------------------------------------------------------------- without a clan

    private void start(Player viewer) {
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "start"), 5, false, m -> {
            icons().frame(m, viewer);
            button(m, viewer, "start", "create", Material.TARGET, (p, t) -> {
                p.closeInventory();
                plugin.askName(p);
            }, "price", plugin.money(plugin.rules().price()));
            button(m, viewer, "start", "list", Material.PAPER, (p, t) -> list(p, 0));
            button(m, viewer, "start", "close", Material.ARROW, (p, t) -> p.closeInventory());
        }));
    }

    public void list(Player viewer, int page) {
        List<Integer> slots = icons().slots("list.clan.slots");
        int per = Math.max(1, slots.size());
        int pages = Math.max(1, (plugin.book().all().size() + per - 1) / per);
        int now = Math.max(0, Math.min(page, pages - 1));
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "list", "page", String.valueOf(now + 1), "pages", String.valueOf(pages)), 6, true, m -> {
            icons().frame(m, viewer);
            List<Clan> all = plugin.book().all();
            for (int i = 0; i < slots.size() && now * per + i < all.size(); i++) {
                clan(m, viewer, all.get(now * per + i), "list", slots.get(i), null);
            }
            if (all.isEmpty()) {
                button(m, viewer, "list", "nobody", Material.BARRIER, null);
            }
            if (now > 0) {
                button(m, viewer, "list", "previous", Material.SPECTRAL_ARROW, (p, t) -> list(p, now - 1));
            }
            if ((now + 1) * per < all.size()) {
                button(m, viewer, "list", "next", Material.SPECTRAL_ARROW, (p, t) -> list(p, now + 1));
            }
            button(m, viewer, "list", "back", Material.ARROW, (p, t) -> open(p));
        }));
    }

    private void clan(Menu m, Player p, Clan c, String menu, int slot, Menu.Click click) {
        m.put(slot, icons().item(icons().or(menu, "clan", Texts.head(plugin.book().skin(c.leader()))), p, menu, "clan", "clan", c.name(), "level", String.valueOf(c.level()), "leader", plugin.book().name(c.leader()),
                "points", ClanFyPlugin.number(c.points()), "count", String.valueOf(c.members().size() + 1), "members", String.valueOf(c.members().size()), "places",
                String.valueOf(plugin.rules().places(c)), "names", names(c)), click);
    }

    /** Everybody, a few in each line: one long line would cover the screen. */
    private String names(Clan c) {
        int per;
        try {
            per = Math.max(1, Integer.parseInt(plugin.messages().raw("gui.lines.names-per-line", "2")));
        } catch (NumberFormatException e) {
            per = 2;
        }
        List<String> all = c.everybody().stream().map(plugin.book()::name).toList();
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < all.size(); i += per) {
            boolean end = i + per >= all.size();
            lines.add(line("lines.names", "names", String.join(", ", all.subList(i, end ? all.size() : i + per)) + (end ? "." : ",")));
        }
        return String.join("\n", lines);
    }

    // ---------------------------------------------------------------- with one

    private void main(Menu m, Player viewer, Clan c) {
        button(m, viewer, "main", "upgrade", Material.END_CRYSTAL, (p, t) -> upgrade(p), "level", String.valueOf(c.level()), "points", ClanFyPlugin.number(c.points()));
        ItemStack chest = icons().button(viewer, "main", "armor", Material.LEATHER_CHESTPLATE, "color", plugin.colorName(plugin.color(c)));
        m.put(icons().slot("main", "armor", 20), dyed(chest, plugin.color(c)), (p, t) -> armor(p));
        clan(m, viewer, c, "main", icons().slot("main", "clan", 22), (p, t) -> members(p));
        button(m, viewer, "main", "spots", Material.WHITE_BED, (p, t) -> spots(p));
        button(m, viewer, "main", "treasury", Material.GOLD_INGOT, (p, t) -> treasury(p), "treasury", plugin.money(c.treasury()));
        button(m, viewer, "main", "list", Material.PAPER, (p, t) -> list(p, 0));
        button(m, viewer, "main", "help", Material.BOOK, null);
        button(m, viewer, "main", "close", Material.ARROW, (p, t) -> p.closeInventory());
    }

    private ItemStack dyed(ItemStack item, String color) {
        int[] rgb = Colors.rgb(plugin.colors().get(color));
        item.editMeta(org.bukkit.inventory.meta.LeatherArmorMeta.class, x -> x.setColor(Color.fromRGB(rgb[0], rgb[1], rgb[2])));
        return item;
    }

    private void upgrade(Player viewer) {
        own(viewer, "upgrade", 5, (m, c) -> {
            Rules.Need need = plugin.rules().next(c.level());
            if (need == null) {
                button(m, viewer, "upgrade", "highest", Material.DIAMOND_BLOCK, null, "level", String.valueOf(c.level()));
            } else {
                button(m, viewer, "upgrade", "level", Material.DIAMOND, (p, t) -> plugin.levelUp(p), "level", String.valueOf(c.level()), "next", String.valueOf(c.level() + 1),
                        "points-ok", line(c.points() >= need.points() ? "lines.enough" : "lines.lacking"), "need-points", ClanFyPlugin.number(need.points()),
                        "coins-ok", line(c.treasury() >= need.coins() ? "lines.enough" : "lines.lacking"), "need-coins", plugin.money(need.coins()), "action", action(viewer, Rules.Right.SPEND, "upgrade.level.action"));
            }
            button(m, viewer, "upgrade", "point", Material.EMERALD, (p, t) -> plugin.buyPoint(p), "points", ClanFyPlugin.number(c.points()), "treasury", plugin.money(c.treasury()),
                    "price", plugin.money(plugin.rules().point(c.level())), "action", action(viewer, Rules.Right.SPEND, "upgrade.point.action"));
            button(m, viewer, "upgrade", "back", Material.ARROW, (p, t) -> open(p));
        });
    }

    public void armor(Player viewer) {
        own(viewer, "armor", 6, (m, c) -> {
            List<Integer> slots = icons().slots("armor.color.slots");
            int i = 0;
            for (String color : plugin.colors().keySet()) {
                if (i >= slots.size()) {
                    break;
                }
                boolean chosen = color.equals(plugin.color(c));
                ItemStack item = icons().item(Armor.leather("CHESTPLATE", Color.WHITE), viewer, "armor", "color", "color", plugin.colorName(color),
                        "action", chosen ? line("armor.color.chosen") : c.leader().equals(viewer.getUniqueId()) ? line("armor.color.action") : line("lines.leader-only"));
                item = dyed(item, color);
                if (chosen) {
                    item.editMeta(x -> x.setEnchantmentGlintOverride(true));
                }
                m.put(slots.get(i++), item, (p, t) -> plugin.chooseColor(p, color));
            }
            List<String> modes = new ArrayList<>();
            Shown now = plugin.armor().mode(viewer.getUniqueId());
            for (Shown mode : Shown.values()) {
                modes.add(line(mode == now ? "lines.mode-now" : "lines.mode-other", "mode", line("lines.mode-" + mode.name().toLowerCase(java.util.Locale.ROOT))));
            }
            button(m, viewer, "armor", "mode", Material.HOPPER, (p, t) -> plugin.nextMode(p), "modes", String.join("\n", modes));
            button(m, viewer, "armor", "back", Material.ARROW, (p, t) -> open(p));
        });
    }

    public void members(Player viewer) {
        own(viewer, "members", 6, (m, c) -> {
            icons().glass(m, viewer, "members", "line", Material.GRAY_STAINED_GLASS_PANE);
            clan(m, viewer, c, "members", icons().slot("members", "clan", 4), null);
            List<Integer> slots = icons().slots("members.member.slots");
            Rules rules = plugin.rules();
            List<UUID> members = new ArrayList<>(c.members());
            members.sort(Comparator.comparing((UUID id) -> c.role(id)).reversed()); // deputies first, else as they came
            for (int i = 0; i < Math.min(slots.size(), rules.slots() + rules.extraSlots()); i++) {
                if (i < members.size()) {
                    member(m, viewer, c, members.get(i), slots.get(i));
                } else if (i < rules.places(c)) {
                    m.put(slots.get(i), icons().button(viewer, "members", "empty", Material.LIGHT_GRAY_STAINED_GLASS_PANE), null);
                } else {
                    m.put(slots.get(i), icons().button(viewer, "members", "locked", Material.RED_STAINED_GLASS_PANE, "price", plugin.money(rules.slotPrice()),
                            "action", action(viewer, Rules.Right.SPEND, "members.locked.action")), (p, t) -> plugin.openSlot(p));
                }
            }
            button(m, viewer, "members", "back", Material.ARROW, (p, t) -> open(p));
        });
    }

    /** A head with what he can do to this member below it, and nothing below it when he can do nothing. */
    private void member(Menu m, Player viewer, Clan c, UUID id, int slot) {
        String name = plugin.book().name(id);
        boolean leads = c.leader().equals(viewer.getUniqueId());
        boolean kick = plugin.clans().canKick(viewer.getUniqueId(), id);
        boolean deputy = c.role(id) == Clan.Role.DEPUTY;
        List<String> can = new ArrayList<>();
        if (kick) {
            can.add(line("members.member.kick"));
        }
        if (leads) {
            can.add(line(deputy ? "members.member.no-deputy" : "members.member.deputy"));
            can.add(line("members.member.pass"));
        }
        m.put(slot, icons().item(icons().or("members", "member", Texts.head(plugin.book().skin(id))), viewer, "members", "member", "player", name,
                "role", plugin.messages().raw(deputy ? "role.deputy" : "role.member", ""), "actions", can.isEmpty() ? "" : "\n" + String.join("\n", can)), can.isEmpty() ? null : (p, t) -> {
            if (t == ClickType.RIGHT && kick) {
                kick(p, id, name);
            } else if (t == ClickType.SHIFT_RIGHT && leads) {
                if (!deputy) {
                    p.closeInventory(); // the question is in the chat
                }
                plugin.toggleDeputy(p, id);
            } else if (t == ClickType.SHIFT_LEFT && leads) {
                p.closeInventory();
                plugin.command().askToPass(p, id);
            }
        });
    }

    private void kick(Player viewer, UUID member, String name) {
        own(viewer, "confirm", 3, (m, c) -> {
            m.put(icons().slot("confirm", "what", 13), icons().item(icons().or("confirm", "what", Texts.head(plugin.book().skin(member))), viewer, "confirm", "what", "player", name), null);
            button(m, viewer, "confirm", "agree", Material.LIME_CONCRETE, (p, t) -> {
                plugin.kick(p, member);
                members(p);
            });
            button(m, viewer, "confirm", "refuse", Material.RED_CONCRETE, (p, t) -> members(p));
        });
    }

    public void treasury(Player viewer) {
        own(viewer, "treasury", 6, (m, c) -> {
            button(m, viewer, "treasury", "has", Material.GOLD_INGOT, null, "treasury", plugin.money(c.treasury()), "balance", plugin.balance(viewer));
            boolean takes = plugin.clans().may(viewer.getUniqueId(), Rules.Right.WITHDRAW);
            List<Long> sums = icons().sums("treasury.sums");
            for (int i = 0; i < sums.size(); i++) {
                long sum = sums.get(i);
                for (String what : new String[] {"invest", "withdraw"}) {
                    boolean in = what.equals("invest");
                    List<Integer> slots = icons().slots("treasury." + what + ".slots");
                    if (i < slots.size()) {
                        m.put(slots.get(i), icons().item(icons().nth(i, "treasury", what, in ? Material.LIME_WOOL : Material.RED_WOOL), viewer, "treasury", what, "sum", plugin.money(sum),
                                "action", in || takes ? "" : closed(Rules.Right.WITHDRAW)), (p, t) -> {
                            if (in) {
                                plugin.invest(p, sum);
                            } else {
                                plugin.withdraw(p, sum);
                            }
                        });
                    }
                }
            }
            button(m, viewer, "treasury", "back", Material.ARROW, (p, t) -> open(p));
        });
    }

    public void spots(Player viewer) {
        own(viewer, "spots", 5, (m, c) -> {
            List<Integer> slots = icons().slots("spots.set.slots");
            Map<Integer, Clan.Spot> spots = new TreeMap<>(c.spots());
            for (int i = 0; i < Math.min(slots.size(), plugin.rules().spotHours().size()); i++) {
                int n = i + 1;
                Clan.Spot s = spots.get(n);
                long wait = plugin.clans().wait(c, n);
                String number = String.valueOf(n);
                if (s != null) { // also when the hours were changed: what stands stays
                    m.put(slots.get(i), icons().button(viewer, "spots", "set", Material.BLUE_BED, "n", number, "world", s.world(), "x", String.valueOf((int) Math.floor(s.x())),
                            "y", String.valueOf((int) Math.floor(s.y())), "z", String.valueOf((int) Math.floor(s.z())), "action", c.leader().equals(viewer.getUniqueId()) ? line("spots.set.action") : ""), (p, t) -> {
                        if (t.isShiftClick()) {
                            plugin.setSpot(p, n);
                        } else {
                            p.closeInventory();
                            plugin.toSpot(p, n);
                        }
                    });
                } else if (wait > 0) {
                    m.put(slots.get(i), icons().button(viewer, "spots", "locked", Material.RED_BED, "n", number, "time", plugin.time(wait)), null);
                } else {
                    m.put(slots.get(i), icons().button(viewer, "spots", "free", Material.RED_BED, "n", number, "action", action(viewer, Rules.Right.POINTS, "spots.free.action")), (p, t) -> plugin.setSpot(p, n));
                }
            }
            button(m, viewer, "spots", "back", Material.ARROW, (p, t) -> open(p));
        });
    }
}
