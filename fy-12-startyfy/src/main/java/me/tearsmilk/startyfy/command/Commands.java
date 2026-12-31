package me.tearsmilk.startyfy.command;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * All commands of the modules. A name another plugin has is left to it (it stays reachable as /startyfy:name) unless the
 * owner lists it in commands.yml. Names of the game itself (/msg, /time) are taken over.
 */
public final class Commands {

    private final StartyFyPlugin plugin;
    private final Map<String, Cmd> running = new LinkedHashMap<>();
    /** Every word we have in the server's list. A word stays there when its module is switched off and then answers so. */
    private final Map<String, Shell> shells = new HashMap<>();
    private final Set<String> left = new TreeSet<>();
    private CommandMap map;
    private Map<String, Command> known;
    private boolean started;
    private volatile boolean syncing;

    public Commands(StartyFyPlugin plugin) {
        this.plugin = plugin;
        try {
            Object server = Bukkit.getServer();
            map = (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
            Method list = map.getClass().getMethod("getKnownCommands");
            @SuppressWarnings("unchecked")
            Map<String, Command> all = (Map<String, Command>) list.invoke(map);
            known = all;
        } catch (ReflectiveOperationException | ClassCastException e) {
            plugin.trouble("The commands of this server cannot be reached, only /" + Brand.COMMAND + " works", e);
        }
    }

    public Collection<Cmd> all() {
        return running.values();
    }

    /** The words of other plugins that we did not take. */
    public Collection<String> left() {
        return left;
    }

    public void add(Cmd cmd) {
        if (map == null) {
            return;
        }
        YamlConfiguration conf = plugin.settings("commands.yml");
        if (lower(conf.getStringList("disabled")).contains(cmd.name)) {
            return;
        }
        running.put(cmd.name, cmd);
        if (Bukkit.getPluginManager().getPermission(cmd.permission) == null) {
            Bukkit.getPluginManager().addPermission(new Permission(cmd.permission, cmd.byDefault));
        }
        List<String> words = new ArrayList<>();
        words.add(cmd.name);
        ConfigurationSection own = conf.getConfigurationSection("aliases");
        if (own != null && own.isList(cmd.name)) {
            words.addAll(lower(own.getStringList(cmd.name)));
        } else {
            words.addAll(Arrays.asList(cmd.aliases));
        }
        Set<String> foreign = foreign();
        Set<String> take = new HashSet<>(lower(conf.getStringList("take")));
        for (String word : words) {
            Shell shell = shells.get(word);
            if (shell == null) {
                shells.put(word, shell = new Shell(word));
            }
            shell.cmd = cmd;
            shell.setPermission(cmd.permission);
            known.put(Brand.command(word), shell);
            known.put(Brand.FIRST_ID + ":" + word, shell); // menus and npcs of the owner may still say so
            Command now = known.get(word);
            if (!cmd.take && !take.contains(word) && (foreign.contains(word) || now != null && now != shell && !vanilla(now))) {
                left.add(word);
            } else {
                left.remove(word);
                if (now != shell) {
                    known.put(word, shell);
                }
            }
            shell.register(map);
        }
        if (started && !syncing) { // a module brings dozens of commands: tell the clients once
            syncing = true;
            plugin.sched().global(() -> {
                syncing = false;
                sync();
            });
        }
    }

    public void remove(Cmd cmd) {
        running.remove(cmd.name, cmd);
    }

    private static List<String> lower(List<String> words) {
        List<String> out = new ArrayList<>();
        words.forEach(w -> out.add(w.toLowerCase(Locale.ROOT).replaceFirst("^/", "").trim()));
        return out;
    }

    private static boolean vanilla(Command c) {
        String type = c.getClass().getName();
        return type.contains("VanillaCommandWrapper") || type.startsWith("org.bukkit.command.defaults") && !(c instanceof org.bukkit.command.PluginCommand);
    }

    /** Words other plugins ask for in their plugin.yml; some of them may start after us. */
    private Set<String> foreign() {
        Set<String> out = new HashSet<>();
        for (Plugin p : Bukkit.getPluginManager().getPlugins()) {
            Map<String, Map<String, Object>> list = p == plugin ? null : p.getDescription().getCommands();
            if (list != null) {
                list.forEach((name, about) -> {
                    out.add(name.toLowerCase(Locale.ROOT));
                    Object aliases = about == null ? null : about.get("aliases");
                    if (aliases instanceof Collection) {
                        ((Collection<?>) aliases).forEach(a -> out.add(String.valueOf(a).toLowerCase(Locale.ROOT)));
                    } else if (aliases != null) {
                        out.add(String.valueOf(aliases).toLowerCase(Locale.ROOT));
                    }
                });
            }
        }
        return out;
    }

    /** The first tick: everything is registered. */
    public void started() {
        started = true;
        if (!left.isEmpty()) {
            plugin.getLogger().info(plugin.messages().raw("log.left", "{list}").replace("{list}", "/" + String.join(", /", left)));
        }
        sync();
    }

    /** Clients learn about the words (the server does this by itself only once at the start). */
    private void sync() {
        try {
            Method m = Bukkit.getServer().getClass().getDeclaredMethod("syncCommands");
            m.setAccessible(true);
            m.invoke(Bukkit.getServer());
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().fine("syncCommands: " + e);
        }
        Bukkit.getOnlinePlayers().forEach(p -> plugin.sched().entity(p, p::updateCommands));
    }

    /** The command of ours that this word (lower case) leads to, or null. */
    public Cmd of(String word) {
        Shell shell = shells.get(word);
        return shell == null || running.get(shell.cmd.name) != shell.cmd ? null : shell.cmd;
    }

    /** Whether the word is ours in the server's list now, not left to another plugin. */
    public boolean holds(String word) {
        return known != null && known.get(word) instanceof Shell && !left.contains(word);
    }

    /** Whether this word (lower case) leads to a command of ours. */
    public boolean owns(String word) {
        return known != null && known.get(word) instanceof Shell;
    }

    /** Runs a command of ours as if the player had typed it, without telling the server the line. On his thread. */
    public void dispatch(CommandSender sender, String label, String[] args) {
        Shell shell = shells.get(Brand.bare(label.toLowerCase(Locale.ROOT)));
        if (shell != null) {
            run(sender, shell.cmd, label, args);
        }
    }

    void run(CommandSender sender, Cmd cmd, String label, String[] args) {
        String word = Brand.bare(label.toLowerCase(Locale.ROOT));
        if (running.get(cmd.name) != cmd) {
            plugin.messages().send(sender, "command.module-off", "module", cmd.module.id);
        } else if (!sender.hasPermission(cmd.permission)) {
            plugin.messages().send(sender, "command.no-permission", "permission", cmd.permission);
        } else if (args.length < cmd.min) {
            usage(sender, cmd, word);
        } else if (cmd.any == null && !(sender instanceof Player)) {
            plugin.messages().send(sender, "command.players-only");
        } else {
            try {
                if (cmd.player != null && sender instanceof Player) {
                    cmd.player.accept((Player) sender, args);
                } else {
                    cmd.any.accept(sender, args);
                }
            } catch (Usage e) {
                usage(sender, cmd, word);
            } catch (RuntimeException | LinkageError e) { // the server itself would print the whole line, with a password in it
                plugin.trouble("/" + cmd.name, e);
                plugin.messages().send(sender, "command.error");
            }
        }
    }

    public void usage(CommandSender sender, Cmd cmd, String label) {
        plugin.messages().send(sender, "command.usage", "usage", "/" + plugin.messages().raw("usage." + cmd.name, cmd.name).replace("{label}", label));
    }

    /** Throw it from a command to show its usage line. */
    public static final class Usage extends RuntimeException {
        public Usage() {
            super(null, null, false, false);
        }
    }

    private final class Shell extends Command {

        volatile Cmd cmd;

        Shell(String word) {
            super(word);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            Commands.this.run(sender, cmd, label, args);
            return true;
        }

        @Override
        public String getDescription() {
            return cmd == null ? "" : plugin.messages().raw("help." + cmd.name, "");
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String label, String[] args) {
            Cmd c = cmd;
            List<String> out = new ArrayList<>();
            if (args.length > 0 && running.get(c.name) == c && sender.hasPermission(c.permission)) {
                Collection<String> words = c.complete.apply(sender, args);
                if (words == null) {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (!(sender instanceof Player) || ((Player) sender).canSee(p)) {
                            out.add(p.getName());
                        }
                    }
                } else {
                    out.addAll(words);
                }
                String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
                out.removeIf(w -> !w.toLowerCase(Locale.ROOT).startsWith(typed));
            }
            return out;
        }
    }
}
