package me.tearsmilk.skillsfy.command;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** One command of plugin.yml with its words: /skills for players, /skillsfy for admins. */
public final class Commands implements TabExecutor, Listener {

    /** A second name of the command. */
    private static final class Alias extends Command implements PluginIdentifiableCommand {
        private final Commands to;

        Alias(String name, String description, Commands to) {
            super(name, description, "/" + name, new ArrayList<>());
            this.to = to;
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return to.onCommand(sender, this, label, args);
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String label, String[] args) {
            return to.onTabComplete(sender, this, label, args);
        }

        @Override
        public Plugin getPlugin() {
            return to.plugin;
        }
    }

    private final SkillsFyPlugin plugin;
    private final String name;
    private final Map<String, Sub> subs = new LinkedHashMap<>();
    /** The words that belong to this plugin even when another one took them first. */
    private final Set<String> mine = new HashSet<>();
    private CommandMap map;

    /** /skills */
    public Commands(SkillsFyPlugin plugin) {
        this(plugin, "skills");
    }

    Commands(SkillsFyPlugin plugin, String name) {
        this.plugin = plugin;
        this.name = name;
    }

    /** A later sub with the same name replaces the earlier one. */
    public void add(Sub sub) {
        subs.put(sub.name, sub);
    }

    public Collection<Sub> all() {
        return subs.values();
    }

    /** The command of plugin.yml and, for /skills, the other names of config.yml. They change on restart only. */
    public void register() {
        PluginCommand command = plugin.getCommand(name);
        command.setExecutor(this);
        command.setTabCompleter(this);
        if (!name.equals("skills")) {
            return;
        }
        try {
            map = (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
        } catch (ReflectiveOperationException | ClassCastException e) {
            plugin.getLogger().warning("commands.aliases do not work on this server: " + e);
            return;
        }
        mine.add("skills");
        mine.addAll(command.getAliases());
        for (String line : plugin.getConfig().getStringList("commands.aliases")) {
            String alias = line.toLowerCase(Locale.ROOT).replace("/", "").trim();
            if (!alias.isEmpty() && !alias.contains(" ") && !alias.contains(":") && mine.add(alias)) {
                map.register(alias, "skillsfy", new Alias(alias, command.getDescription(), this));
            }
        }
        if (plugin.getConfig().getBoolean("commands.force")) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
        }
    }

    /** Another plugin has a command with the same name: the players still get this one. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String[] words = e.getMessage().split(" ", 2);
        if (words[0].length() < 2 || !mine.contains(words[0].substring(1).toLowerCase(Locale.ROOT))) {
            return;
        }
        Command now = map.getCommand(words[0].substring(1).toLowerCase(Locale.ROOT));
        if (!(now instanceof PluginIdentifiableCommand) || ((PluginIdentifiableCommand) now).getPlugin() != plugin) {
            e.setMessage("/skillsfy:skills" + (words.length > 1 ? " " + words[1] : ""));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String word = args.length == 0 ? sender instanceof Player && subs.containsKey("open") ? "open" : "help" : args[0].toLowerCase(Locale.ROOT);
        Sub sub = subs.get(word);
        String[] rest = args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length);
        if (sub == null || !sub.shown()) {
            plugin.messages().send(sender, "command.unknown", "label", name);
        } else if (!sender.hasPermission(sub.permission)) {
            plugin.messages().send(sender, "command.no-permission");
        } else {
            sub.run(sender, rest);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> all = new ArrayList<>();
        if (args.length == 1) {
            subs.values().stream().filter(s -> s.shown() && sender.hasPermission(s.permission)).forEach(s -> all.add(s.name));
        } else if (args.length > 1) {
            Sub sub = subs.get(args[0].toLowerCase(Locale.ROOT));
            if (sub != null && sub.shown() && sender.hasPermission(sub.permission)) {
                all.addAll(sub.complete(sender, Arrays.copyOfRange(args, 1, args.length)));
            }
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        all.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(typed));
        return all;
    }

    /** The words this sender may use, a line for each: "help.skills.NAME". */
    void help(CommandSender sender) {
        plugin.messages().send(sender, "help." + name + ".title");
        for (Sub s : subs.values()) {
            String text = plugin.messages().raw("help." + name + "." + s.name, "");
            if (s.shown() && !text.isEmpty() && sender.hasPermission(s.permission)) {
                sender.sendMessage(plugin.messages().line(sender, "help." + name + "." + s.name));
            }
        }
    }
}
