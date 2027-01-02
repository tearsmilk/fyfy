package me.tearsmilk.bossfy.command;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightManager;
import me.tearsmilk.bossfy.fight.FightRequest;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/** join, leave, info, list, start, stop, reload, help. */
public final class BaseCommands {

    private final BossFyPlugin plugin;

    private BaseCommands(BossFyPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(BossFyPlugin plugin) {
        BaseCommands c = new BaseCommands(plugin);
        c.add("join", "bossfy.join", c::join, 1);
        c.add("leave", "bossfy.join", c::leave, 0);
        c.add("info", "bossfy.use", c::info, 0);
        c.add("list", "bossfy.use", c::list, 0);
        c.add("start", "bossfy.admin", c::start, 3);
        c.add("stop", "bossfy.admin", c::stop, 1);
        c.add("reload", "bossfy.admin", c::reload, 0);
        c.add("help", "bossfy.use", c::help, 0);
        plugin.commands().add(new ArenaCommand(plugin));
    }

    /** @param words 1: the first argument is a running arena; 3: a boss, then an arena */
    private void add(String name, String permission, BiConsumer<CommandSender, String[]> code, int words) {
        plugin.commands().add(new Sub(name, permission) {
            @Override
            public void run(CommandSender sender, String[] args) {
                code.accept(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                List<String> out = new ArrayList<>();
                if (words == 1 && args.length == 1) {
                    plugin.fights().all().forEach(f -> out.add(f.arena.id));
                } else if (words == 3 && args.length == 1) {
                    out.add("random");
                    plugin.bosses().all().forEach(b -> out.add(b.id));
                } else if (words == 3 && args.length == 2) {
                    plugin.arenas().all().forEach(a -> out.add(a.id));
                }
                return out;
            }
        });
    }

    private void join(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "command.players-only");
        } else if (!plugin.getConfig().getBoolean("join.enabled")) {
            plugin.messages().send(sender, "join.disabled");
        } else {
            Fight f = args.length > 0 ? plugin.fights().in(args[0].toLowerCase(Locale.ROOT)) : null;
            if (f == null && args.length == 0) { // the one that has a boss already, otherwise any
                for (Fight x : plugin.fights().all()) {
                    f = f == null || x.active() && !f.active() ? x : f;
                }
            }
            plugin.fights().join((Player) sender, f);
        }
    }

    private void leave(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "command.players-only");
            return;
        }
        Player p = (Player) sender;
        Arena a = plugin.arenas().at(p.getLocation());
        if (a == null) {
            plugin.messages().send(p, "leave.not-there");
        } else if (plugin.combat().fighting(p)) {
            plugin.messages().send(p, "join.combat");
        } else {
            plugin.fights().leave(p, a);
            plugin.messages().send(p, "leave.done");
        }
    }

    private void info(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        for (Fight f : plugin.fights().all()) {
            m.send(sender, "info." + f.state().name().toLowerCase(Locale.ROOT), f.values());
            DamageLedger.Share s = sender instanceof Player ? f.ledger.share(((Player) sender).getUniqueId()) : null;
            if (s != null) {
                m.send(sender, "info.share", "percent", m.percent(s.part), "place", String.valueOf(s.place), "damage", m.number(s.damage));
            }
        }
        long next = plugin.cycle().nextIn();
        if (plugin.cycle().waiting()) {
            m.send(sender, "info.waiting", "count", String.valueOf(plugin.getConfig().getInt("schedule.min-players")));
        } else if (next >= 0) {
            m.send(sender, "info.next", "time", m.time(next));
        } else if (plugin.fights().all().isEmpty()) {
            m.send(sender, "info.none");
        }
        int queue = plugin.fights().queue().size();
        if (queue > 0) {
            m.send(sender, "info.queue", "count", String.valueOf(queue));
        }
    }

    private void list(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        m.send(sender, "list.title", "count", String.valueOf(plugin.bosses().all().size()));
        plugin.bosses().themes().forEach((id, name) -> {
            StringBuilder line = new StringBuilder();
            for (BossType b : plugin.bosses().all()) {
                if (b.theme.equals(id)) {
                    line.append(line.length() == 0 ? "" : "&7, ").append("&r").append(b.name).append(" &7(").append(b.id).append(")");
                }
            }
            if (line.length() > 0) {
                sender.sendMessage(Messages.format(null, m.raw("list.theme", "{theme}: {bosses}"), "theme", name, "bosses", line.toString()));
            }
        });
    }

    private void start(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        String boss = args.length > 0 && !args[0].equalsIgnoreCase("random") ? args[0] : null;
        String arena = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null;
        int countdown = -1;
        if (args.length > 2) {
            try {
                countdown = Math.max(0, Integer.parseInt(args[2]));
            } catch (NumberFormatException e) {
                m.send(sender, "help.start");
                return;
            }
        }
        if (boss != null && plugin.bosses().get(boss) == null) {
            m.send(sender, "command.no-boss", "id", boss);
            return;
        }
        if (arena != null && plugin.arenas().get(arena) == null) {
            m.send(sender, "command.no-arena", "id", arena);
            return;
        }
        FightManager.Answer a = plugin.fights().submit(new FightRequest(plugin.bosses().get(boss), arena, FightRequest.Source.COMMAND, null, null, countdown) {
            @Override
            public void failed(String reason) {
                plugin.getLogger().warning(m.raw("fail." + reason, reason));
                if (sender instanceof Player && !reason.equals("stopped")) { // the console has it from the line above
                    m.send(sender, "fail." + reason);
                }
            }
        });
        m.send(sender, a == FightManager.Answer.REFUSED && plugin.arenas().all().isEmpty() ? "start.no-arenas" : "start." + a.name().toLowerCase(Locale.ROOT));
    }

    private void stop(CommandSender sender, String[] args) {
        int n = 0;
        for (Fight f : plugin.fights().all()) {
            if (args.length == 0 || f.arena.id.equalsIgnoreCase(args[0])) {
                f.stop("stopped");
                n++;
            }
        }
        // what an admin has ordered and nobody has seen yet; cores of players keep their place
        n += plugin.fights().cancel(r -> r.source == FightRequest.Source.COMMAND && (args.length == 0 || args[0].equalsIgnoreCase(r.arena)));
        plugin.messages().send(sender, n == 0 ? "stop.none" : "stop.done", "count", String.valueOf(n));
    }

    private void reload(CommandSender sender, String[] args) {
        plugin.sched().global(() -> {
            List<String> problems = plugin.reloadAll();
            plugin.messages().send(sender, problems.isEmpty() ? "reload.done" : "reload.problems", "count", String.valueOf(problems.size()),
                    "bosses", String.valueOf(plugin.bosses().all().size()));
            problems.stream().limit(10).forEach(p -> sender.sendMessage(Messages.format(null, "&7- &f") + p));
        });
    }

    private void help(CommandSender sender, String[] args) {
        plugin.messages().send(sender, "help.title");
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
