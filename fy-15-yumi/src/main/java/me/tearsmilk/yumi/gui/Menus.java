package me.tearsmilk.yumi.gui;

import me.tearsmilk.yumi.YumiPlugin;
import me.tearsmilk.yumi.command.Actor;
import me.tearsmilk.yumi.command.YumiCommand;
import me.tearsmilk.yumi.core.Group;
import me.tearsmilk.yumi.core.Guard;
import me.tearsmilk.yumi.core.Service;
import me.tearsmilk.yumi.core.Span;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/** /yumi: the players who are here, the groups, and what a player has. Everything it does goes through the same rules as the commands. */
public final class Menus {

    private static final int PAGE = 28;
    private final YumiPlugin plugin;

    public Menus(YumiPlugin plugin) {
        this.plugin = plugin;
    }

    private Icons icons() {
        return plugin.icons();
    }

    private void open(Player p, Menu menu) {
        plugin.menuListener().open(p, menu);
    }

    private void frame(Menu m, Player p) {
        int size = m.size();
        for (int i = 0; i < size; i++) {
            if (i < 9 || i >= size - 9 || i % 9 == 0 || i % 9 == 8) {
                boolean corner = i == 0 || i == 8 || i == size - 9 || i == size - 1;
                icons().fill(m, p, corner ? "corner" : "filler", i);
            }
        }
    }

    /** The i-th place inside of the frame. */
    private static int inside(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    private String shown(String group) {
        String text = plugin.service().display(group);
        return text.isEmpty() ? group : text;
    }

    private void pages(Menu m, Player p, int page, int count, IntConsumer turn) {
        if (page > 0) {
            m.put(48, icons().button(p, "common", "previous", Material.ARROW), (x, t) -> turn.accept(page - 1));
        }
        if ((page + 1) * PAGE < count) {
            m.put(50, icons().button(p, "common", "next", Material.ARROW), (x, t) -> turn.accept(page + 1));
        }
    }

    /** The players who are here, for those who give groups. */
    public void main(Player viewer, int page) {
        open(viewer, new Menu(icons().title(viewer, "main"), 6, true, m -> {
            frame(m, viewer);
            List<Player> all = Bukkit.getOnlinePlayers().stream().map(o -> (Player) o).filter(viewer::canSee)
                    .sorted(Comparator.comparing((Player o) -> -plugin.service().rights(o.getUniqueId()).primary.weight).thenComparing(Player::getName)).collect(Collectors.toList());
            for (int i = 0; i < PAGE && page * PAGE + i < all.size(); i++) {
                Player o = all.get(page * PAGE + i);
                UUID id = o.getUniqueId();
                String name = o.getName();
                m.put(inside(i), icons().item(head(o), viewer, "main", "player", "player", name, "group", shown(plugin.service().primaryGroup(id)), "groups", groups(id)),
                        (x, t) -> player(x, id, name));
            }
            m.put(49, icons().button(viewer, "main", "groups", Material.NAME_TAG, "count", String.valueOf(plugin.service().groups().all().size() - 1)), (x, t) -> list(x, 0));
            pages(m, viewer, page, all.size(), to -> main(viewer, to));
        }));
    }

    private static ItemStack head(OfflinePlayer of) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof SkullMeta && of.isOnline()) { // the skin is known, nobody has to be asked
            ((SkullMeta) meta).setOwningPlayer(of);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** One line for each group of his. */
    private String groups(UUID id) {
        List<String> out = new ArrayList<>();
        plugin.service().groups(id).forEach((g, end) -> out.add(icons().line("gui.line", "group", shown(g), "time", plugin.lasts(end))));
        return String.join("\n", out);
    }

    /** All groups of one player, a click gives or takes. */
    public void player(Player viewer, UUID id, String name) {
        open(viewer, new Menu(icons().title(viewer, "player", "player", name), 6, true, m -> {
            frame(m, viewer);
            Service service = plugin.service();
            Actor actor = plugin.actor(viewer);
            Map<String, Long> his = service.groups(id);
            boolean may = viewer.hasPermission("yumi.admin.group") && Guard.above(actor, service.rights(id), viewer.getUniqueId().equals(id));
            int i = 0;
            for (Group g : service.groups().all()) {
                if (g.id.equals(Group.DEFAULT) || i >= PAGE) {
                    continue;
                }
                Long end = his.get(g.id);
                boolean can = may && Guard.above(actor, g.weight);
                ItemStack icon = icons().button(viewer, "player", end == null ? "group" : "group-has", end == null ? Material.GRAY_DYE : Material.LIME_DYE,
                        "group", shown(g.id), "time", end == null ? "" : plugin.lasts(end), "how", can ? icons().line(end == null ? "gui.how-give" : "gui.how-take") : "");
                m.put(inside(i++), icon, !can ? null : (x, t) -> {
                    if (end != null && t.isRightClick()) {
                        YumiCommand.change(plugin, x, "take", id, name, g.id, Span.FOREVER);
                    } else if (t.isShiftClick()) {
                        time(x, id, name, g.id);
                    } else if (end == null && t.isLeftClick()) {
                        YumiCommand.change(plugin, x, "give", id, name, g.id, Span.FOREVER);
                    }
                });
            }
            m.put(45, icons().button(viewer, "common", "back", Material.ARROW), (x, t) -> main(x, 0));
        }));
    }

    private void time(Player viewer, UUID id, String name, String group) {
        plugin.menuListener().ask(viewer, "ask.time", text -> {
            Span time = Span.parse(text);
            if (time == null) {
                plugin.messages().send(viewer, "deny.time", "time", text);
            } else if (viewer.hasPermission("yumi.admin.group")) { // it may be gone by now
                YumiCommand.change(plugin, viewer, "give", id, name, group, time);
            }
            player(viewer, id, name);
        });
    }

    public void list(Player viewer, int page) {
        open(viewer, new Menu(icons().title(viewer, "groups"), 6, true, m -> {
            frame(m, viewer);
            Service service = plugin.service();
            Map<String, Integer> members = service.members();
            List<Group> all = new ArrayList<>(service.groups().all());
            for (int i = 0; i < PAGE && page * PAGE + i < all.size(); i++) {
                Group g = all.get(page * PAGE + i);
                m.put(inside(i), icons().button(viewer, "groups", g.id.equals(Group.DEFAULT) ? "default" : "group", Material.NAME_TAG, "group", shown(g.id), "id", g.id, "weight", String.valueOf(g.weight),
                        "count", String.valueOf(members.getOrDefault(g.id, 0)), "nodes", String.valueOf(g.nodes.own.size()), "example", service.groupPrefix(g.id) + viewer.getName() + service.groupSuffix(g.id)), null);
            }
            m.put(45, icons().button(viewer, "common", "back", Material.ARROW), (x, t) -> main(x, 0));
            pages(m, viewer, page, all.size(), to -> list(viewer, to));
        }));
    }

    /** For everybody: what he has and until when. */
    public void own(Player p) {
        open(p, new Menu(icons().title(p, "own"), 3, true, m -> {
            frame(m, p);
            int i = 0;
            for (Map.Entry<String, Long> e : plugin.service().groups(p.getUniqueId()).entrySet()) {
                if (i < 7) {
                    m.put(10 + i++, icons().button(p, "own", "group", Material.NAME_TAG, "group", shown(e.getKey()), "time", plugin.lasts(e.getValue())), null);
                }
            }
            if (i == 0) {
                m.put(13, icons().button(p, "own", "none", Material.GRAY_DYE), null);
            }
        }));
    }
}
