package me.tearsmilk.rainfy.command;

import me.tearsmilk.rainfy.RainFyPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BiConsumer;

/** /rain. Every subcommand is registered with its permission, action and tab completion. */
public final class RainCommand implements TabExecutor {

    private static final class Sub {
        final String permission;
        final BiConsumer<CommandSender, String[]> run;
        final BiFunction<CommandSender, String[], List<String>> complete;

        Sub(String permission, BiConsumer<CommandSender, String[]> run, BiFunction<CommandSender, String[], List<String>> complete) {
            this.permission = permission;
            this.run = run;
            this.complete = complete;
        }
    }

    private final RainFyPlugin plugin;
    private final Map<String, Sub> subs = new LinkedHashMap<>();

    public RainCommand(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param permission null for everybody
     * @param run        gets all arguments, args[0] is the name of the subcommand
     * @param complete   gives candidates for the last argument (filtering by prefix is done here), may be null
     */
    public void add(String name, String permission, BiConsumer<CommandSender, String[]> run,
                    BiFunction<CommandSender, String[], List<String>> complete) {
        subs.put(name, new Sub(permission, run, complete));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = args.length == 0 ? (sender instanceof Player && subs.containsKey("shop") ? "shop" : "help") : args[0].toLowerCase(Locale.ROOT);
        Sub sub = subs.get(name);
        if (sub == null) {
            sub = subs.get("help");
        }
        if (sub.permission != null && !sender.hasPermission(sub.permission)) {
            plugin.messages().send(sender, "general.no-permission");
        } else {
            sub.run.accept(sender, args.length == 0 ? new String[] {name} : args);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> all = new ArrayList<>();
        if (args.length == 1) {
            for (Map.Entry<String, Sub> e : subs.entrySet()) {
                if (e.getValue().permission == null || sender.hasPermission(e.getValue().permission)) {
                    all.add(e.getKey());
                }
            }
        } else {
            Sub sub = subs.get(args[0].toLowerCase(Locale.ROOT));
            if (sub != null && sub.complete != null && (sub.permission == null || sender.hasPermission(sub.permission))) {
                all.addAll(sub.complete.apply(sender, args));
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        all.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(typed));
        Collections.sort(all);
        return all;
    }
}
