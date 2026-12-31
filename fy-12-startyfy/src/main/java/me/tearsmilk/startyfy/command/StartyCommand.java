package me.tearsmilk.startyfy.command;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** /starty: menu, help, status, on/off, reload. */
public final class StartyCommand implements TabExecutor {

    private final StartyFyPlugin plugin;

    public StartyCommand(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String word = args.length == 0 ? sender instanceof Player ? "menu" : "status" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("startyfy.admin");
        if (word.equals("help") || !admin && word.equals("menu")) {
            help(sender, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null);
        } else if (!admin) {
            plugin.messages().send(sender, "command.no-permission", "permission", "startyfy.admin");
        } else if (word.equals("menu") && sender instanceof Player) {
            menu((Player) sender);
        } else if (word.equals("status") || word.equals("menu")) {
            status(sender);
        } else if (word.equals("reload")) {
            plugin.sched().global(() -> reload(sender));
        } else if (word.equals("export") && args.length > 1 && (args[1].equalsIgnoreCase("deluxemenus") || args[1].equalsIgnoreCase("chestcommands"))) {
            try {
                plugin.messages().send(sender, "starty.exported", "file", me.tearsmilk.startyfy.gui.MenuExport.write(plugin, args[1].equalsIgnoreCase("deluxemenus")).getPath());
            } catch (IOException e) {
                plugin.trouble("export", e);
                plugin.messages().send(sender, "command.error");
            }
        } else if (word.equals("menus")) {
            Module m = plugin.modules().get("custom");
            if (m instanceof me.tearsmilk.startyfy.custom.CustomModule && m.on()) {
                ((me.tearsmilk.startyfy.custom.CustomModule) m).admin(sender, args);
            } else {
                plugin.messages().send(sender, "command.module-off", "module", "custom");
            }
        } else if ((word.equals("on") || word.equals("off")) && args.length > 1 && plugin.modules().get(args[1].toLowerCase(Locale.ROOT)) != null) {
            plugin.sched().global(() -> turn(sender, plugin.modules().get(args[1].toLowerCase(Locale.ROOT)), word.equals("on")));
        } else {
            plugin.messages().send(sender, "command.usage", "usage", "/" + plugin.messages().raw("usage.starty", "").replace("{label}", label));
        }
        return true;
    }

    private void reload(CommandSender sender) {
        List<String> problems = plugin.reloadAll();
        plugin.messages().send(sender, problems.isEmpty() ? "starty.reloaded" : "starty.reloaded-problems", "count", String.valueOf(problems.size()));
        problems.stream().limit(10).forEach(p -> sender.sendMessage(Messages.format(null, "&7- &f{text}", "text", Messages.literal(p))));
    }

    private void turn(CommandSender sender, Module m, boolean on) {
        if (!on && sender instanceof Player && fromConsole(m)) {
            plugin.messages().send(sender, "starty.console-only", "module", m.id);
            return;
        }
        try {
            plugin.modules().turn(m, on);
        } catch (IOException e) {
            plugin.trouble("modules/" + m.id + ".yml", e);
            plugin.messages().send(sender, "command.error");
            return;
        }
        reload(sender);
        plugin.messages().send(sender, "starty.module-line", values(m));
    }

    private String[] values(Module m) {
        Messages t = plugin.messages();
        String state = m.state().name().toLowerCase(Locale.ROOT);
        return new String[] {"module", m.id, "name", t.raw("module." + m.id + ".name", m.id), "about", t.raw("module." + m.id + ".about", ""),
                "state", t.raw("starty.state." + state, state).replace("{why}", t.raw(m.why(), m.why())),
                "click", t.raw("gui.starty.click-" + (m.on() ? fromConsole(m) ? "console" : "on" : m.state() == Module.State.OFF ? "off" : "stuck"), "").replace("{module}", m.id)};
    }

    /** The login can be switched off only from the console: a stolen operator account must not open the doors for everybody. */
    private static boolean fromConsole(Module m) {
        return m.id.equals("auth") || m.id.equals("premium");
    }

    private void status(CommandSender sender) {
        plugin.messages().send(sender, "starty.status", "version", plugin.getDescription().getVersion());
        for (Module m : plugin.modules().all()) {
            sender.sendMessage(plugin.messages().line(sender, "starty.module-line", values(m)));
        }
        Collection<String> left = plugin.commands().left();
        if (!left.isEmpty()) {
            sender.sendMessage(plugin.messages().line(sender, "starty.left", "list", "/" + String.join(", /", left)));
        }
    }

    private void help(CommandSender sender, String module) {
        Module m = module == null ? null : plugin.modules().get(module);
        if (m != null && !m.on()) {
            plugin.messages().send(sender, "starty.help-off", values(m));
            return;
        }
        plugin.messages().send(sender, m == null ? "starty.help" : "starty.help-one", m == null ? new String[0] : values(m));
        for (Module each : plugin.modules().all()) {
            if (!each.on() || m != null && m != each) {
                continue;
            }
            if (m == null) {
                sender.sendMessage(plugin.messages().line(sender, "starty.help-module", values(each)));
                continue;
            }
            for (Cmd c : plugin.commands().all()) {
                if (c.module == each && sender.hasPermission(c.permission())) {
                    sender.sendMessage(plugin.messages().line(sender, "starty.help-line", "usage",
                            plugin.messages().raw("usage." + c.name, c.name).replace("{label}", c.name), "about", plugin.messages().raw("help." + c.name, "")));
                }
            }
        }
    }

    private void menu(Player p) {
        Icons icons = plugin.icons();
        Menu menu = icons.menu(p, "starty", 5);
        int[] slots = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 29, 30, 31, 32, 33};
        int n = 0;
        for (Module m : plugin.modules().all()) {
            String look = icons.line("starty", "module-" + m.id, "PAPER");
            menu.put(slots[n++], icons.text(Icons.look(m.on() ? look + " glow" : look, Material.PAPER), p, "starty", "module", values(m)), (pl, type) -> {
                if (type.isRightClick()) {
                    pl.closeInventory();
                    help(pl, m.id);
                } else if (!m.on() && m.state() != Module.State.OFF) { // it is switched on already and cannot work: nothing to write into its file
                    plugin.messages().send(pl, "starty.stuck", values(m));
                    menu(pl);
                } else {
                    plugin.sched().global(() -> {
                        turn(pl, m, m.state() == Module.State.OFF);
                        plugin.sched().entity(pl, () -> menu(pl));
                    });
                }
            });
        }
        menu.put(40, icons.button(p, "starty", "reload", Material.COMPARATOR), (pl, type) -> plugin.sched().global(() -> {
            reload(pl);
            plugin.sched().entity(pl, () -> menu(pl));
        }));
        plugin.menus().open(p, menu);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission("startyfy.admin");
        if (args.length == 1) {
            out.add("help");
            if (admin) {
                for (String s : new String[] {"menu", "status", "on", "off", "reload", "export", "menus"}) {
                    out.add(s);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("export")) {
            out.add("deluxemenus");
            out.add("chestcommands");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("menus")) {
            out.addAll(java.util.Arrays.asList("reload", "list", "open"));
        } else if (args.length >= 3 && args[0].equalsIgnoreCase("menus") && args[1].equalsIgnoreCase("open") && admin) {
            Module m = plugin.modules().get("custom");
            if (args.length == 3 && m instanceof me.tearsmilk.startyfy.custom.CustomModule && m.on()) {
                out.addAll(((me.tearsmilk.startyfy.custom.CustomModule) m).ids());
            } else if (args.length == 4) {
                org.bukkit.Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
            }
        } else if (args.length == 2) {
            plugin.modules().all().forEach(m -> out.add(m.id));
        }
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(args[args.length - 1].toLowerCase(Locale.ROOT)));
        return out;
    }
}
