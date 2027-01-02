package me.tearsmilk.yumi.command;

import me.tearsmilk.yumi.YumiPlugin;
import me.tearsmilk.yumi.core.Group;
import me.tearsmilk.yumi.core.GroupFile;
import me.tearsmilk.yumi.core.Guard;
import me.tearsmilk.yumi.core.Nodes;
import me.tearsmilk.yumi.core.Person;
import me.tearsmilk.yumi.core.Service;
import me.tearsmilk.yumi.core.Span;
import me.tearsmilk.yumi.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** /yumi. */
public final class YumiCommand implements TabExecutor {

    private static final List<String> SETTINGS = Arrays.asList("prefix", "suffix", "display", "weight", "parent", "inherit", "permission");
    private static final List<String> TIMES = Arrays.asList("1h", "1d", "7d", "30d", "1m", "3m", "1y", "forever");

    private final YumiPlugin plugin;

    public YumiCommand(YumiPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String path, String... values) {
        plugin.messages().send(to, path, values);
    }

    private boolean may(CommandSender who, String node) {
        if (who.hasPermission("yumi.admin." + node)) {
            return true;
        }
        say(who, "deny.permission");
        return false;
    }

    private static boolean admin(CommandSender who) {
        return who.hasPermission("yumi.admin.info") || who.hasPermission("yumi.admin.group") || who.hasPermission("yumi.admin.permission") || who.hasPermission("yumi.admin.edit");
    }

    private Names.Who who(CommandSender from, String name) {
        Names.Who w = Names.find(plugin.service(), name);
        if (w == null) {
            say(from, "deny.player", "player", name);
        }
        return w;
    }

    /** From this word to the end; null = it is not a time, and he was told. */
    private Span time(CommandSender from, String[] a, int at) {
        if (a.length <= at) {
            return Span.FOREVER;
        }
        String text = String.join(" ", Arrays.copyOfRange(a, at, a.length));
        Span time = Span.parse(text);
        if (time == null) {
            say(from, "deny.time", "time", text);
        }
        return time;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (a.length == 0) {
            if (!(s instanceof Player)) {
                plugin.messages().sendList(s, "help");
            } else if (!s.hasPermission("yumi.use") && !admin(s)) {
                say(s, "deny.permission");
            } else if (s.hasPermission("yumi.admin.info")) {
                plugin.menus().main((Player) s, 0);
            } else {
                plugin.menus().own((Player) s);
            }
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "group":
                group(s, a);
                break;
            case "permission":
                permission(s, a);
                break;
            case "user":
                user(s, a);
                break;
            case "list":
                list(s);
                break;
            case "reload":
                if (may(s, "reload")) {
                    say(s, plugin.reloadAll() ? "reloaded" : "reloaded-errors");
                }
                break;
            default:
                if (!admin(s)) {
                    say(s, "deny.permission");
                } else {
                    plugin.messages().sendList(s, "help");
                }
        }
        return true;
    }

    // ---------------------------------------------------------------- players

    /** Whether this may be done to him; he is told why not. */
    private boolean reach(CommandSender s, Guard.Actor actor, UUID id, String name) {
        if (Guard.above(actor, plugin.service().rights(id), s instanceof Player && ((Player) s).getUniqueId().equals(id))) {
            return true;
        }
        say(s, "deny.above", "player", name);
        return false;
    }

    /** Why it was not done; also for the menu. */
    public static void refused(YumiPlugin plugin, CommandSender s, Service.Result r, String player, String group) {
        switch (r.no) {
            case NO_GROUP:
                plugin.messages().send(s, "deny.group", "group", group);
                break;
            case NOTHING:
                plugin.messages().send(s, "deny.change", "player", player);
                break;
            case FORBIDDEN:
                plugin.getLogger().warning(s.getName() + " was not allowed to change " + player + ", he does not have " + r.node + " himself");
                plugin.messages().send(s, Guard.guarded(r.node) ? "deny.guarded" : "deny.node", "node", r.node);
                break;
            default:
                plugin.messages().send(s, "deny.disk");
        }
    }

    /** give, take, set; also from the menu. @return whether it is done, he was told either way */
    public static boolean change(YumiPlugin plugin, CommandSender s, String what, UUID id, String name, String group, Span time) {
        Service service = plugin.service();
        Actor actor = plugin.actor(s);
        Group g = service.groups().get(group);
        if (!s.hasPermission("yumi.admin.group")) { // a menu may still be open
            plugin.messages().send(s, "deny.permission");
            return false;
        }
        if (!Guard.above(actor, service.rights(id), s instanceof Player && ((Player) s).getUniqueId().equals(id))) {
            plugin.messages().send(s, "deny.above", "player", name);
            return false;
        }
        if (g != null && !Guard.above(actor, g.weight)) {
            plugin.messages().send(s, "deny.above-group", "group", service.display(g.id));
            return false;
        }
        String by = s.getName();
        Service.Result r = what.equals("take") ? service.take(actor, id, group, by) : what.equals("give") ? service.give(actor, id, name, group, time, by)
                : service.set(actor, id, name, group, time, by);
        if (!r.ok()) {
            refused(plugin, s, r, name, group);
            return false;
        }
        String show = service.display(group);
        String lasts = plugin.lasts(r.after.groups.getOrDefault(group, 0L));
        plugin.messages().send(s, "group." + what, "group", show, "player", name, "time", lasts);
        plugin.getLogger().info(by + ": " + what + " " + group + " " + name + (what.equals("take") ? "" : " (" + (r.after.groups.getOrDefault(group, 0L) == 0 ? "forever" : "until " + plugin.date(r.after.groups.get(group))) + ")"));
        Player p = Bukkit.getPlayer(id);
        if (p != null && p != s) {
            plugin.messages().send(p, "you." + what, "group", show, "time", lasts);
            plugin.sched().entity(p, () -> plugin.sound(p, what.equals("take") ? "ended" : "given"));
        }
        return true;
    }

    private void group(CommandSender s, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        switch (what) {
            case "":
                usage(s, "group");
                return;
            case "give":
            case "set":
            case "take": {
                if (!may(s, "group")) {
                    return;
                }
                if (a.length < 4) {
                    usage(s, "group");
                    return;
                }
                String g = a[3].toLowerCase(Locale.ROOT);
                if (plugin.service().groups().get(g) == null && !what.equals("take")) { // one that was deleted can still be taken away
                    say(s, "deny.group", "group", a[3]);
                    return;
                }
                Span time = what.equals("take") ? Span.FOREVER : time(s, a, 4);
                Names.Who who = time == null ? null : who(s, a[2]);
                if (who != null && change(plugin, s, what, who.id, who.name, g, time) && who.fresh) {
                    say(s, "group.fresh", "player", who.name);
                }
                return;
            }
            case "create":
            case "delete":
            case "info":
                if (a.length < 3) {
                    usage(s, "edit");
                    return;
                }
                one(s, what, a[2].toLowerCase(Locale.ROOT), a.length > 3 ? a[3] : "");
                return;
            default:
                if (a.length < 3) {
                    one(s, "info", what, "");
                } else {
                    setting(s, what, a);
                }
        }
    }

    private void one(CommandSender s, String what, String id, String word) {
        if (!may(s, what.equals("info") ? "info" : "edit")) {
            return;
        }
        Service service = plugin.service();
        Group g = service.groups().get(id);
        if (what.equals("create")) {
            if (g != null) {
                say(s, "edit.exists", "group", id);
            } else if (!Group.validId(id)) {
                say(s, "edit.name");
            } else if (service.members().getOrDefault(id, 0) > 0 && !Guard.above(plugin.actor(s), Integer.MAX_VALUE)) { // he may be below those who still have it
                say(s, "deny.held", "group", id);
            } else {
                String no = plugin.edit(plugin.actor(s), s.getName(), "create " + id, GroupFile.set(id, "weight", "1"), GroupFile.set(id, "display", GroupFile.quote(id)),
                        GroupFile.set(id, "prefix", GroupFile.quote("{display} &f")), GroupFile.set(id, "suffix", "\"\""), GroupFile.set(id, "inherit", "true"),
                        GroupFile.set(id, "parents", "[]"), GroupFile.set(id, "permissions", "[]"));
                edited(s, no, "edit.created", id);
            }
            return;
        }
        if (g == null) {
            say(s, "deny.group", "group", id);
            return;
        }
        if (what.equals("info")) {
            info(s, g);
            return;
        }
        if (id.equals(Group.DEFAULT)) {
            say(s, "edit.default");
        } else if (!Guard.above(plugin.actor(s), g.weight)) {
            say(s, "deny.above-group", "group", service.display(id));
        } else if (!word.equalsIgnoreCase("confirm")) {
            say(s, "edit.confirm", "group", id, "count", String.valueOf(service.members().getOrDefault(id, 0)));
        } else {
            edited(s, plugin.edit(plugin.actor(s), s.getName(), "delete " + id, GroupFile.delete(id)), "edit.deleted", id);
        }
    }

    private void edited(CommandSender s, String no, String done, String id) {
        if (no == null) {
            say(s, done, "group", plugin.service().groups().get(id) == null ? id : plugin.service().display(id));
            return;
        }
        String[] w = no.split(" ");
        String node = w.length > 1 ? w[1] : "";
        if (w[0].equals("deny.hurts")) {
            say(s, w[0], "group", plugin.service().display(node));
        } else {
            say(s, w.length > 1 && Guard.guarded(node) ? "deny.guarded" : w[0], "node", node, "group", id);
        }
    }

    /** /yumi group GROUP SETTING VALUE. */
    private void setting(CommandSender s, String id, String[] a) {
        if (!may(s, "edit")) {
            return;
        }
        Group g = plugin.service().groups().get(id);
        if (g == null) {
            say(s, "deny.group", "group", id);
            return;
        }
        Guard.Actor actor = plugin.actor(s);
        if (!Guard.above(actor, g.weight)) {
            say(s, "deny.above-group", "group", plugin.service().display(id));
            return;
        }
        String key = a[2].toLowerCase(Locale.ROOT);
        String value = a.length > 3 ? String.join(" ", Arrays.copyOfRange(a, 3, a.length)) : null;
        GroupFile.Change change = null;
        switch (key) {
            case "prefix":
            case "suffix":
            case "display":
                if (value != null) { // quotes keep a space at the end
                    change = GroupFile.set(id, key, GroupFile.quote(value.length() > 1 && value.startsWith("\"") && value.endsWith("\"") ? value.substring(1, value.length() - 1) : value));
                }
                break;
            case "weight":
                if (value != null && value.matches("\\d{1,6}") && !id.equals(Group.DEFAULT)) {
                    if (!Guard.above(actor, Integer.parseInt(value))) {
                        say(s, "deny.above-group", "group", plugin.service().display(id));
                        return;
                    }
                    change = GroupFile.set(id, key, value);
                }
                break;
            case "inherit":
                if (value != null && value.matches("true|false")) {
                    change = GroupFile.set(id, key, value);
                }
                break;
            case "parent":
                if (a.length > 4 && a[3].matches("(?i)add|remove")) {
                    String p = a[4].toLowerCase(Locale.ROOT);
                    if (a[3].equalsIgnoreCase("add") && (plugin.service().groups().get(p) == null || p.equals(id))) {
                        say(s, "deny.group", "group", a[4]);
                        return;
                    }
                    List<String> parents = new ArrayList<>(g.parents);
                    parents.remove(p);
                    if (a[3].equalsIgnoreCase("add")) {
                        parents.add(p);
                    }
                    change = GroupFile.set(id, "parents", "[" + String.join(", ", quoted(parents)) + "]");
                }
                break;
            case "permission": {
                boolean unset = a.length == 5 && a[3].equalsIgnoreCase("unset");
                boolean set = a.length > 4 && a.length < 7 && a[3].equalsIgnoreCase("set") && (a.length == 5 || a[5].matches("(?i)true|false"));
                if (unset || set) {
                    String node = a[4].toLowerCase(Locale.ROOT);
                    if (!Nodes.valid(node)) {
                        say(s, "deny.valid", "node", a[4]);
                        return;
                    }
                    change = GroupFile.node(id, node, unset ? null : a.length == 5 || a[5].equalsIgnoreCase("true"));
                }
                break;
            }
            default:
        }
        if (change == null) {
            usage(s, "edit");
            return;
        }
        edited(s, plugin.edit(actor, s.getName(), String.join(" ", Arrays.copyOfRange(a, 1, a.length)), change), "edit.done", id);
    }

    private static List<String> quoted(List<String> all) {
        List<String> out = new ArrayList<>();
        all.forEach(o -> out.add(GroupFile.quote(o)));
        return out;
    }

    private void usage(CommandSender s, String which) {
        plugin.messages().sendList(s, "usage." + which);
    }

    private void permission(CommandSender s, String[] a) {
        if (!may(s, "permission")) {
            return;
        }
        boolean set = a.length > 3 && a[1].equalsIgnoreCase("set");
        if (!set && !(a.length == 4 && a[1].equalsIgnoreCase("unset"))) {
            usage(s, "permission");
            return;
        }
        String node = a[3].toLowerCase(Locale.ROOT);
        if (!Nodes.valid(node)) {
            say(s, "deny.valid", "node", a[3]);
            return;
        }
        boolean said = a.length > 4 && a[4].matches("(?i)true|false");
        boolean value = !said || a[4].equalsIgnoreCase("true");
        Span time = set ? time(s, a, said ? 5 : 4) : Span.FOREVER;
        Names.Who who = time == null ? null : who(s, a[2]);
        Actor actor = plugin.actor(s);
        if (who == null || !reach(s, actor, who.id, who.name)) {
            return;
        }
        Service service = plugin.service();
        Service.Result r = set ? service.node(actor, who.id, who.name, node, value, time, s.getName()) : service.unset(actor, who.id, node, s.getName());
        if (!r.ok()) {
            refused(plugin, s, r, who.name, "");
            return;
        }
        Person.Own own = r.after.nodes.get(node);
        say(s, set ? value ? "permission.set" : "permission.denied" : "permission.unset", "node", node, "player", who.name, "time", plugin.lasts(own == null ? 0 : own.end));
        plugin.getLogger().info(s.getName() + ": permission " + (set ? "set" : "unset") + " " + who.name + " " + node + (set ? " " + value + (own.end == 0 ? "" : " until " + plugin.date(own.end)) : ""));
        if (set && node.equals("*") && value) {
            say(s, "permission.all", "player", who.name);
        }
        if (who.fresh) {
            say(s, "group.fresh", "player", who.name);
        }
    }

    // ---------------------------------------------------------------- what is there

    private void user(CommandSender s, String[] a) {
        if (!may(s, "info")) {
            return;
        }
        if (a.length < 2) {
            usage(s, "user");
            return;
        }
        Names.Who who = who(s, a[1]);
        if (who == null) {
            return;
        }
        Service service = plugin.service();
        Person p = service.person(who.id);
        String none = plugin.messages().raw("info.none", "-");
        plugin.messages().sendList(s, "info.user", "player", who.name, "uuid", who.id.toString(), "group", name(service.primaryGroup(who.id)), "prefix", service.prefix(who.id) + who.name + service.suffix(who.id));
        Map<String, Long> groups = service.groups(who.id);
        groups.forEach((g, end) -> line(s, "info.group-line", "group", service.display(g), "time", plugin.lasts(end)));
        p.groups.keySet().stream().filter(g -> !groups.containsKey(g)).forEach(g -> line(s, "info.group-line", "group", g, "time", plugin.messages().raw("info.deleted", "")));
        if (p.groups.isEmpty()) {
            line(s, "info.group-line", "group", none, "time", "");
        }
        p.nodes.forEach((n, o) -> line(s, o.value ? "info.node-line" : "info.node-line-denied", "node", n, "time", plugin.lasts(o.end)));
    }

    /** "default" has no name of its own in the file, usually. */
    private String name(String group) {
        String show = plugin.service().display(group);
        return show.isEmpty() ? group : show;
    }

    private void line(CommandSender s, String path, String... values) {
        s.sendMessage(Messages.format(null, plugin.messages().raw(path, path), values));
    }

    private void info(CommandSender s, Group g) {
        Service service = plugin.service();
        List<String> from = new ArrayList<>();
        service.groups().line(g.id).stream().skip(1).forEach(o -> from.add(o.id));
        String none = plugin.messages().raw("info.none", "-");
        plugin.messages().sendList(s, "info.group", "group", name(g.id), "id", g.id, "weight", String.valueOf(g.weight), "count", String.valueOf(service.members().getOrDefault(g.id, 0)),
                "example", service.groupPrefix(g.id) + "Nick" + service.groupSuffix(g.id), "from", from.isEmpty() ? none : String.join(", ", from));
        if (g.nodes.own.isEmpty()) {
            line(s, "info.node-none");
        }
        g.nodes.own.forEach((n, v) -> line(s, v ? "info.node-line" : "info.node-line-denied", "node", n, "time", ""));
    }

    private void list(CommandSender s) {
        if (!may(s, "info")) {
            return;
        }
        say(s, "info.list");
        Map<String, Integer> members = plugin.service().members();
        plugin.service().groups().all().forEach(g -> line(s, "info.list-line", "group", name(g.id), "id", g.id, "weight", String.valueOf(g.weight),
                "count", g.id.equals(Group.DEFAULT) ? plugin.messages().raw("info.everybody", "") : String.valueOf(members.getOrDefault(g.id, 0)), "nodes", String.valueOf(g.nodes.own.size())));
    }

    // ---------------------------------------------------------------- completion

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (admin(s) || s.hasPermission("yumi.admin.reload")) {
            String last = a[a.length - 1].toLowerCase(Locale.ROOT);
            for (String word : words(s, a)) {
                if (word.toLowerCase(Locale.ROOT).startsWith(last) && out.size() < 200) {
                    out.add(word);
                }
            }
        }
        return out;
    }

    private static List<String> players() {
        List<String> out = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out;
    }

    private static List<String> nodes(String typed) {
        List<String> out = new ArrayList<>();
        if (typed.isEmpty()) {
            out.add("*");
        }
        for (Permission p : Bukkit.getPluginManager().getPermissions()) {
            out.add(p.getName().toLowerCase(Locale.ROOT));
        }
        Collections.sort(out);
        return out;
    }

    private List<String> words(CommandSender s, String[] a) {
        int n = a.length;
        String first = a[0].toLowerCase(Locale.ROOT);
        String second = n > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        String third = n > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
        if (n == 1) {
            return Arrays.asList("group", "permission", "user", "list", "reload", "help");
        }
        List<String> groups = plugin.service().allGroups();
        if (first.equals("user")) {
            return n == 2 ? players() : n == 3 ? Collections.singletonList("info") : Collections.emptyList();
        }
        if (first.equals("permission")) {
            if (n == 2) {
                return Arrays.asList("set", "unset");
            }
            if (n == 3) {
                return players();
            }
            if (n == 4) {
                Names.Who who = second.equals("unset") && s.hasPermission("yumi.admin.info") ? Names.find(plugin.service(), a[2]) : null;
                return who == null ? nodes(a[3]) : new ArrayList<>(plugin.service().person(who.id).nodes.keySet());
            }
            List<String> more = new ArrayList<>(n == 5 ? Arrays.asList("true", "false") : Collections.emptyList());
            more.addAll(n < 7 ? TIMES : Collections.emptyList());
            return second.equals("set") ? more : Collections.emptyList();
        }
        if (!first.equals("group")) {
            return Collections.emptyList();
        }
        if (n == 2) {
            List<String> out = new ArrayList<>(Arrays.asList("give", "take", "set", "create", "delete", "info"));
            out.addAll(groups);
            return out;
        }
        switch (second) {
            case "give":
            case "take":
            case "set":
                if (n == 3) {
                    return players();
                }
                if (n == 4) {
                    List<String> out = new ArrayList<>(groups);
                    if (second.equals("take")) {
                        Names.Who who = Names.find(plugin.service(), a[2]);
                        out = who == null ? out : new ArrayList<>(plugin.service().person(who.id).groups.keySet());
                    } else if (second.equals("give")) {
                        out.remove(Group.DEFAULT);
                    }
                    return out;
                }
                return n == 5 && !second.equals("take") ? TIMES : Collections.emptyList();
            case "create":
                return Collections.emptyList();
            case "delete":
            case "info":
                return n == 3 ? groups : n == 4 && second.equals("delete") ? Collections.singletonList("confirm") : Collections.emptyList();
            default:
        }
        Group g = plugin.service().groups().get(second);
        if (n == 3) {
            return SETTINGS;
        }
        if (g == null) {
            return Collections.emptyList();
        }
        switch (third) {
            case "parent":
                return n == 4 ? Arrays.asList("add", "remove") : n == 5 ? a[3].equalsIgnoreCase("remove") ? g.parents : groups : Collections.emptyList();
            case "inherit":
                return n == 4 ? Arrays.asList("true", "false") : Collections.emptyList();
            case "permission":
                return n == 4 ? Arrays.asList("set", "unset") : n == 5 ? a[3].equalsIgnoreCase("unset") ? new ArrayList<>(g.nodes.own.keySet()) : nodes(a[4])
                        : n == 6 && a[3].equalsIgnoreCase("set") ? Arrays.asList("true", "false") : Collections.emptyList();
            case "prefix":
            case "suffix":
            case "display":
                return n == 4 && third.length() == 6 ? Collections.singletonList(third.equals("prefix") ? g.prefix : g.suffix) : Collections.emptyList();
            default:
                return Collections.emptyList();
        }
    }
}
