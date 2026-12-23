package me.tearsmilk.volcanofy.command;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /volcano. Modules add their own words with {@link #add}. */
public final class Commands implements TabExecutor {

    private final VolcanoFyPlugin plugin;
    private final Map<String, Sub> subs = new LinkedHashMap<>();

    public Commands(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** A later sub with the same name replaces the earlier one. */
    public void add(Sub sub) {
        subs.put(sub.name, sub);
    }

    public Collection<Sub> all() {
        return subs.values();
    }

    /** The command of plugin.yml and the aliases of config.yml. Aliases change on restart only. */
    public void register() {
        PluginCommand main = plugin.getCommand("volcano");
        main.setExecutor(this);
        main.setTabCompleter(this);
        List<String> aliases = plugin.getConfig().getStringList("command-aliases");
        if (aliases.isEmpty()) {
            return;
        }
        try {
            CommandMap map = (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            for (String alias : aliases) {
                String name = alias.toLowerCase(Locale.ROOT).replace("/", "").trim();
                if (!name.isEmpty() && !name.contains(" ")) {
                    map.register(name, "volcanofy", new Command(name, main.getDescription(), "/" + name, new ArrayList<>()) {
                        @Override
                        public boolean execute(CommandSender sender, String label, String[] args) {
                            return onCommand(sender, this, label, args);
                        }

                        @Override
                        public List<String> tabComplete(CommandSender sender, String label, String[] args) {
                            return onTabComplete(sender, this, label, args);
                        }
                    });
                }
            }
        } catch (ReflectiveOperationException | ClassCastException e) {
            plugin.getLogger().warning("command-aliases do not work on this server: " + e);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = args.length == 0 ? subs.containsKey("menu") && sender instanceof org.bukkit.entity.Player ? "menu" : "info"
                : args[0].toLowerCase(Locale.ROOT);
        Sub sub = subs.get(name);
        if (sub == null) {
            plugin.messages().send(sender, "command.unknown", "label", label);
        } else if (!sender.hasPermission(sub.permission)) {
            plugin.messages().send(sender, "command.no-permission");
        } else {
            sub.run(sender, args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> all = new ArrayList<>();
        if (args.length == 1) {
            subs.values().stream().filter(s -> sender.hasPermission(s.permission)).forEach(s -> all.add(s.name));
        } else if (args.length > 1) {
            Sub sub = subs.get(args[0].toLowerCase(Locale.ROOT));
            if (sub != null && sender.hasPermission(sub.permission)) {
                all.addAll(sub.complete(sender, Arrays.copyOfRange(args, 1, args.length)));
            }
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        all.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(typed));
        return all;
    }
}
