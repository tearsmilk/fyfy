package me.tearsmilk.kitfy.command;

import me.tearsmilk.kitfy.KitFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The names /kit and /kits, from the config (commands). They win over commands of other plugins, which come back when this one stops. */
public final class Aliases {

    private final KitFyPlugin plugin;
    private final PluginCommand target;
    private final Map<String, Command> mine = new HashMap<>();
    private final Map<String, Command> replaced = new HashMap<>();
    /** The names of the last {@link #apply}. */
    private List<String> applied = new ArrayList<>();

    public Aliases(KitFyPlugin plugin, PluginCommand target) {
        this.plugin = plugin;
        this.target = target;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Command> known() throws ReflectiveOperationException {
        CommandMap map = (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
        return (Map<String, Command>) map.getClass().getMethod("getKnownCommands").invoke(map);
    }

    /** Make the server know exactly the names of the config. On the global thread. */
    public synchronized void apply() {
        List<String> names = plugin.getConfig().getStringList("commands");
        if (names.equals(applied)) {
            return; // on Folia other threads read the command list: touch it only when needed
        }
        remove();
        applied = names;
        try {
            Map<String, Command> known = known();
            for (String raw : names) {
                String name = raw.toLowerCase(Locale.ROOT).replace("/", "").trim();
                if (name.isEmpty() || name.contains(" ") || known.get(name) == target) {
                    continue;
                }
                Command alias = new Alias(name);
                Command old = known.get(name);
                if (old != null) {
                    replaced.put(name, old);
                    plugin.getLogger().info("/" + name + " belongs to this plugin now, not to another one any more (config.yml, commands)");
                }
                known.put(name, alias);
                mine.put(name, alias);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("The names from commands could not be registered: " + e);
        }
        sync();
        update();
    }

    /**
     * Players' commands go through a second table of the server that is filled from the list above only
     * after the start (1.19 - 1.20.4 and every plain Spigot). Without it such a name is an unknown command.
     * Newer Paper has one table behind the list, which is then no plain map.
     */
    private void sync() {
        try {
            if (known() instanceof HashMap) {
                Method sync = Bukkit.getServer().getClass().getDeclaredMethod("syncCommands");
                sync.setAccessible(true);
                sync.invoke(Bukkit.getServer());
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("The names from commands may not work for players: " + e);
        }
    }

    public synchronized void remove() {
        try {
            Map<String, Command> known = known();
            for (Map.Entry<String, Command> e : mine.entrySet()) {
                if (known.get(e.getKey()) == e.getValue()) {
                    known.remove(e.getKey());
                    if (replaced.containsKey(e.getKey())) {
                        known.put(e.getKey(), replaced.get(e.getKey()));
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // nothing was registered on such a server
        }
        mine.clear();
        replaced.clear();
        applied = new ArrayList<>();
    }

    /** Tell clients that are already here about the new names. */
    private void update() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(player, player::updateCommands);
        }
    }

    private final class Alias extends Command {

        Alias(String name) {
            super(name, target.getDescription(), "/" + name + " help", new ArrayList<>());
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return target.execute(sender, label, args);
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String label, String[] args) {
            return target.tabComplete(sender, label, args);
        }
    }
}
