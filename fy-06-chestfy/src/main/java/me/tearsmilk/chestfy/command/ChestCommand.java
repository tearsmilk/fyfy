package me.tearsmilk.chestfy.command;

import me.tearsmilk.chestfy.ChestFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** /cfy: without arguments it opens the own storage, otherwise it runs a {@link Sub}. */
public final class ChestCommand implements TabExecutor {

    private final ChestFyPlugin plugin;
    private final Map<String, Sub> subs = new LinkedHashMap<>();
    /** One thread, so that "set-slots" and "give-slots" for the same offline player stay in order. */
    private final ThreadPoolExecutor lookups = new ThreadPoolExecutor(1, 1, 5L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
        Thread thread = new Thread(task, "ChestFy lookup");
        thread.setDaemon(true);
        return thread;
    });

    public ChestCommand(ChestFyPlugin plugin) {
        this.plugin = plugin;
        lookups.allowCoreThreadTimeOut(true);
        add("open", "chestfy.admin", (sender, args) -> open(sender, args));
        // The global thread: the command names of the server change too.
        add("reload", "chestfy.admin", (sender, args) -> plugin.sched().global(() -> {
            List<String> broken = plugin.reloadAll();
            answer(sender, () -> plugin.messages().send(sender, broken.isEmpty() ? "general.reloaded" : "general.reload-failed",
                    "files", String.join(", ", broken)));
        }));
        add("help", null, (sender, args) -> plugin.messages().sendList(sender,
                sender.hasPermission("chestfy.admin") ? "help.admin" : "help.player"));
        new SlotCommands(plugin, this);
        new MoneyCommands(plugin, this);
        add("export", new ExportSub(plugin));
    }

    void add(String name, Sub sub) {
        subs.put(name, sub);
    }

    private void add(String name, String permission, BiConsumer<CommandSender, String[]> run) {
        add(name, new Sub() {
            @Override
            public String permission() {
                return permission;
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                run.accept(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return name.equals("open") && args.length == 1 ? null : new ArrayList<>();
            }
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                plugin.messages().sendList(sender, "help.admin");
            } else if (!sender.hasPermission("chestfy.use") || !sender.hasPermission("chestfy.command")) {
                plugin.messages().send(sender, "general.no-permission");
            } else {
                Player player = (Player) sender;
                plugin.sessions().open(player, player.getUniqueId(), 0);
            }
            return true;
        }
        Sub sub = subs.get(args[0].toLowerCase(Locale.ROOT));
        if (sub == null) {
            plugin.messages().send(sender, "general.unknown-command");
        } else if (sub.permission() != null && !sender.hasPermission(sub.permission())) {
            plugin.messages().send(sender, "general.no-permission");
        } else {
            sub.run(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (Map.Entry<String, Sub> e : subs.entrySet()) {
                if (e.getValue().permission() == null || sender.hasPermission(e.getValue().permission())) {
                    options.add(e.getKey());
                }
            }
        } else if (args.length > 1) {
            Sub sub = subs.get(args[0].toLowerCase(Locale.ROOT));
            if (sub == null || sub.permission() != null && !sender.hasPermission(sub.permission())) {
                return options;
            }
            List<String> given = sub.complete(sender, Arrays.copyOfRange(args, 1, args.length));
            if (given == null) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    options.add(p.getName());
                }
            } else {
                options.addAll(given);
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(typed));
        return options;
    }

    private void open(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.players-only");
        } else if (args.length != 1) {
            plugin.messages().send(sender, "open.usage");
        } else {
            Player viewer = (Player) sender;
            target(sender, args[0], owner -> plugin.sched().entity(viewer,
                    () -> plugin.sessions().open(viewer, owner.getUniqueId(), 0), () -> { }));
        }
    }

    /**
     * Find a player by name, online or not, without stopping the server: the lookup of an offline
     * name may ask the internet. Unknown names are answered here. The result comes on any thread.
     */
    void target(CommandSender sender, String name, Consumer<OfflinePlayer> found) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            found.accept(online);
            return;
        }
        lookups.execute(() -> {
            @SuppressWarnings("deprecation")
            OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
            if (offline.hasPlayedBefore() || plugin.storages().exists(offline.getUniqueId())) {
                found.accept(offline);
            } else {
                answer(sender, () -> plugin.messages().send(sender, "general.unknown-player", "player", name));
            }
        });
    }

    /** Run on a thread where this sender may be written to. */
    void answer(CommandSender sender, Runnable task) {
        if (sender instanceof Player) {
            plugin.sched().entity((Player) sender, task, () -> { });
        } else if (plugin.isEnabled()) {
            plugin.sched().global(task);
        }
    }
}
