package me.tearsmilk.eventyfy.command;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Request;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.event.VolcanoService;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** info, tp, list, start, stop, point, reload, help. The rest is added by the other parts. */
public final class BaseCommands {

    private final EventyFyPlugin plugin;

    private BaseCommands(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(EventyFyPlugin plugin) {
        BaseCommands c = new BaseCommands(plugin);
        c.add("info", "eventyfy.use", c::info, a -> new ArrayList<>());
        c.add("tp", "eventyfy.tp", c::tp, a -> new ArrayList<>());
        plugin.commands().add(new Sub("list", "eventyfy.use") {
            @Override
            public void run(CommandSender sender, String[] args) {
                run(sender, args, null);
            }

            @Override
            public void run(CommandSender sender, String[] args, EventType event) {
                c.list(sender, event);
            }
        });
        plugin.commands().add(new Sub("start", "eventyfy.admin") {
            @Override
            public void run(CommandSender sender, String[] args) {
                run(sender, args, null);
            }

            @Override
            public void run(CommandSender sender, String[] args, EventType event) {
                c.start(sender, args, event);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args, EventType event) {
                return c.startWords(args, event);
            }
        });
        c.add("stop", "eventyfy.admin", c::stop, a -> new ArrayList<>());
        c.add("point", "eventyfy.admin", c::point, a -> a.length == 1 ? Arrays.asList("add", "remove", "list") : new ArrayList<>());
        c.add("reload", "eventyfy.admin", c::reload, a -> new ArrayList<>());
        c.add("help", "eventyfy.use", c::help, a -> new ArrayList<>());
    }

    private void add(String name, String permission, BiConsumer<CommandSender, String[]> code, Function<String[], List<String>> words) {
        plugin.commands().add(new Sub(name, permission) {
            @Override
            public void run(CommandSender sender, String[] args) {
                code.accept(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return words.apply(args);
            }
        });
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    private void info(CommandSender sender, String[] args) {
        Volcano v = plugin.volcanoes().current();
        if (v != null) {
            plugin.messages().send(sender, v.kind.event, "info." + v.phase().key(), plugin.volcanoes().values(v));
        }
        long next = plugin.cycle().nextIn();
        if (plugin.cycle().waiting() && v == null) {
            say(sender, "info.waiting", "count", String.valueOf(plugin.getConfig().getInt("schedule.min-players")));
        } else if (next >= 0) {
            say(sender, "info.next", "time", plugin.messages().time(next));
        } else if (v == null) {
            say(sender, "info.none");
        }
    }

    private void tp(CommandSender sender, String[] args) {
        if (sender instanceof Player) {
            plugin.teleports().request((Player) sender);
        } else {
            say(sender, "command.players-only");
        }
    }

    private void list(CommandSender sender, EventType only) {
        for (EventType e : plugin.kinds().events()) {
            if (only != null && e != only) {
                continue;
            }
            Collection<VolcanoKind> kinds = plugin.kinds().all(e);
            plugin.messages().send(sender, e, "list.title", "event", plugin.messages().plain("event." + e.key()), "count", String.valueOf(kinds.size()));
            for (VolcanoKind k : kinds) {
                sender.sendMessage(Messages.format(null, plugin.messages().raw("list.line", "{kind} {id}"), "kind", k.name, "id", k.id));
            }
        }
    }

    private List<String> startWords(String[] args, EventType event) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.add("random");
            plugin.kinds().all(event).forEach(k -> out.add(k.id));
        } else if (args.length == 2) {
            out.addAll(Arrays.asList("here", "point", "random"));
        } else if (args.length == 3 && args[1].equalsIgnoreCase("point")) {
            for (int i = 1; i <= plugin.points().list().size(); i++) {
                out.add(String.valueOf(i));
            }
        }
        return out;
    }

    private void start(CommandSender sender, String[] args, EventType event) {
        String name = args.length == 0 ? "random" : args[0].toLowerCase(Locale.ROOT);
        VolcanoKind kind = plugin.kinds().get(name);
        if (kind == null && !name.equals("random")) {
            say(sender, "command.no-kind", "id", name);
            return;
        }
        String where = args.length < 2 ? "random" : args[1].toLowerCase(Locale.ROOT);
        Location at = null;
        if (where.equals("here")) {
            if (!(sender instanceof Player)) {
                say(sender, "command.players-only");
                return;
            }
            at = ((Player) sender).getLocation().getBlock().getLocation();
            Block b = at.getBlock();
            for (int i = 0; i < 6 && b.isPassable(); i++) {
                b = b.getRelative(BlockFace.DOWN);
            }
            if (b.isPassable()) {
                at.setY(Double.NaN); // flying: the ground of the column
            } else {
                at = b.getLocation();
            }
        } else if (where.equals("point")) {
            if (args.length < 3) {
                List<Location> points = plugin.points().usable();
                at = points.isEmpty() ? null : points.get((int) (Math.random() * points.size()));
            } else {
                at = args[2].matches("\\d{1,6}") ? plugin.points().at(Integer.parseInt(args[2]) - 1) : null;
            }
            if (at == null) {
                say(sender, "point.unknown");
                return;
            }
        } else if (!where.equals("random")) {
            say(sender, "help.start");
            return;
        }
        VolcanoService.Answer a = plugin.volcanoes().start(new Request(kind, event, Request.Source.COMMAND, at, 0, null, null) {
            @Override
            public void placed(Volcano v) {
                plugin.messages().send(sender, v.kind.event, "start.placed", plugin.volcanoes().values(v));
            }

            @Override
            public void failed(String reason) {
                say(sender, "fail." + reason);
            }
        });
        say(sender, "start." + a.name().toLowerCase(Locale.ROOT));
    }

    private void stop(CommandSender sender, String[] args) {
        plugin.sched().global(() -> say(sender, plugin.volcanoes().stop() ? "stop.done" : "stop.none"));
    }

    private void point(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        if (word.equals("add")) {
            if (!(sender instanceof Player)) {
                say(sender, "command.players-only");
                return;
            }
            Block b = ((Player) sender).getLocation().getBlock();
            for (int i = 0; i < 4 && b.isPassable(); i++) {
                b = b.getRelative(BlockFace.DOWN);
            }
            if (b.isPassable()) {
                say(sender, "point.in-air");
                return;
            }
            plugin.points().add(b.getLocation());
            say(sender, "point.added", "count", String.valueOf(plugin.points().list().size()));
        } else if (word.equals("remove") && args.length > 1 && args[1].matches("\\d{1,6}")) {
            say(sender, plugin.points().remove(Integer.parseInt(args[1]) - 1) ? "point.removed" : "point.unknown");
        } else if (word.equals("list")) {
            List<String> all = plugin.points().list();
            say(sender, all.isEmpty() ? "point.none" : "point.title", "count", String.valueOf(all.size()));
            for (int i = 0; i < all.size(); i++) {
                sender.sendMessage(Messages.format(null, "&e" + (i + 1) + " &7" + all.get(i)));
            }
        } else {
            say(sender, "help.point");
        }
    }

    private void reload(CommandSender sender, String[] args) {
        plugin.sched().global(() -> {
            List<String> problems = plugin.reloadAll();
            say(sender, problems.isEmpty() ? "reload.done" : "reload.problems", "count", String.valueOf(problems.size()),
                    "kinds", String.valueOf(plugin.kinds().all().size()));
            if (!(sender.equals(Bukkit.getConsoleSender()))) { // the console has them already
                problems.stream().limit(10).forEach(p -> sender.sendMessage(Messages.format(null, "&7- &f") + p));
            }
        });
    }

    private void help(CommandSender sender, String[] args) {
        say(sender, "help.title");
        for (Sub s : plugin.commands().all()) {
            String line = plugin.messages().raw("help." + s.name, "");
            if (!line.isEmpty() && sender.hasPermission(s.permission)) {
                for (String l : line.split("\n")) {
                    sender.sendMessage(Messages.format(null, l));
                }
            }
        }
    }
}
