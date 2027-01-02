package me.tearsmilk.kitfy.command;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.economy.BuiltInEconomy;
import me.tearsmilk.kitfy.economy.Economy;
import me.tearsmilk.kitfy.importer.Importer;
import me.tearsmilk.kitfy.kit.Kit;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** /kit, /kits and /kitfy. A word that is none of the commands is the name of a kit. */
public final class KitCommand implements CommandExecutor, TabCompleter {

    private static final List<String> PLAYER = Arrays.asList("list", "preview", "box", "claim", "help");
    private static final List<String> ADMIN = Arrays.asList("create", "edit", "delete", "give", "reset", "bundle", "mystery", "import", "set", "eco", "info", "reload");
    /** What /kit set takes, and how it is read. */
    private static final Map<String, String> SETTINGS = new LinkedHashMap<>();

    static {
        for (String s : new String[] {"name", "category", "icon", "message", "title", "subtitle", "sound", "currency", "bundle.name", "bundle.color", "bundle.badge", "bundle.material"}) {
            SETTINGS.put(s, "text");
        }
        for (String s : new String[] {"enabled", "hidden", "one-time", "first-join", "auto-equip", "bundle.sell"}) {
            SETTINGS.put(s, "flag");
        }
        for (String s : new String[] {"price", "bundle.price", "order", "limit.count"}) {
            SETTINGS.put(s, "number");
        }
        for (String s : new String[] {"cooldown", "limit.period", "playtime"}) {
            SETTINGS.put(s, "time");
        }
        for (String s : new String[] {"permissions", "worlds", "commands", "description"}) {
            SETTINGS.put(s, "list");
        }
        SETTINGS.put("permission", "permission");
    }

    private final KitFyPlugin plugin;

    public KitCommand(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String path, String... values) {
        plugin.messages().send(to, path, values);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        Player p = sender instanceof Player ? (Player) sender : null;
        boolean admin = ADMIN.contains(sub) && plugin.kits().get(sub) == null || ADMIN.contains(sub) && a.length > 1;
        if (!sender.hasPermission(admin ? "kitfy.admin" : "kitfy.use")) {
            say(sender, "general.no-permission");
            return true;
        }
        if (admin) {
            admin(sender, p, sub, a);
            return true;
        }
        if (sub.equals("help") || p == null && sub.isEmpty()) {
            plugin.messages().sendList(sender, "help.player");
            if (sender.hasPermission("kitfy.admin")) {
                plugin.messages().sendList(sender, "help.admin");
            }
        } else if (sub.equals("list")) {
            list(sender, p);
        } else if (p == null) {
            say(sender, "general.only-players");
        } else if (sub.isEmpty()) {
            plugin.menus().open(p);
        } else if (sub.equals("preview")) {
            if (a.length < 2) {
                say(p, "kit.usage-preview");
            } else {
                plugin.menus().preview(p, a[1].toLowerCase(Locale.ROOT));
            }
        } else if (sub.equals("box") || sub.equals("claim") && a.length == 1) {
            plugin.claims().box(p);
        } else {
            plugin.claims().claim(p, plugin.kits().get(sub.equals("claim") ? a[1] : a[0]), "kit");
        }
        return true;
    }

    private void list(CommandSender sender, Player p) {
        List<Kit> kits = plugin.menus().list(p);
        if (kits.isEmpty()) {
            say(sender, "kit.none");
            return;
        }
        say(sender, "list.title");
        for (Kit k : kits) {
            String state = "list.ready";
            String time = "";
            if (p != null) {
                String no = plugin.claims().why(p, k);
                Desk.Answer a = plugin.desk().look(p.getUniqueId(), k.rules, Clock.now());
                state = no != null ? "list.locked" : a.no == null ? state : a.no == Desk.No.ONCE ? "list.once" : "list.wait";
                time = plugin.time(a.wait);
            }
            sender.sendMessage(plugin.messages().get(state, "id", k.id, "kit", plugin.name(k), "time", time));
        }
    }

    /** The name as it is now; null when nobody has ever heard of him. */
    private OfflinePlayer find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        UUID known = plugin.desk().find(name);
        if (known != null) {
            return Bukkit.getOfflinePlayer(known);
        }
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            if (name.equalsIgnoreCase(o.getName())) {
                return o;
            }
        }
        return null;
    }

    private static int number(String[] a, int at) {
        return a.length > at && a[at].matches("[1-9]\\d{0,2}") ? Integer.parseInt(a[at]) : a.length > at ? 0 : 1;
    }

    private void admin(CommandSender sender, Player p, String sub, String[] a) {
        switch (sub) {
            case "create":
                if (p == null || a.length < 2) {
                    say(sender, p == null ? "general.only-players" : "admin.usage-create");
                } else {
                    plugin.adminMenu().create(p, a[1].toLowerCase(Locale.ROOT));
                }
                return;
            case "edit":
                if (p == null) {
                    say(sender, "general.only-players");
                } else if (a.length < 2) {
                    plugin.adminMenu().open(p);
                } else {
                    plugin.adminMenu().edit(p, a[1].toLowerCase(Locale.ROOT));
                }
                return;
            case "delete": {
                Kit k = a.length > 1 ? plugin.kits().get(a[1]) : null;
                if (k == null) {
                    say(sender, a.length > 1 ? "kit.unknown" : "admin.usage-delete", "kit", a.length > 1 ? a[1] : "");
                } else if (a.length < 3 || !a[2].equalsIgnoreCase("confirm")) {
                    say(sender, "admin.confirm", "kit", k.id);
                } else {
                    plugin.adminMenu().delete(k.id, ok -> say(sender, ok ? "admin.deleted" : "admin.not-saved", "kit", k.id));
                }
                return;
            }
            case "give": {
                OfflinePlayer to = a.length > 2 ? find(a[1]) : null;
                Kit k = a.length > 2 ? plugin.kits().get(a[2]) : null;
                if (a.length < 3 || to == null || k == null || k.version == null) {
                    say(sender, a.length < 3 ? "admin.usage-give" : to == null ? "general.no-player" : k == null ? "kit.unknown" : "kit.broken", "kit", a.length > 2 ? a[2] : "");
                } else {
                    say(sender, plugin.claims().bundles(to.getUniqueId(), to.getName() == null ? a[1] : to.getName(), k.id, 1), "kit", plugin.name(k), "player", a[1]);
                }
                return;
            }
            case "bundle":
            case "mystery":
                bundle(sender, p, sub.equals("mystery"), a);
                return;
            case "reset": {
                OfflinePlayer to = a.length > 1 ? find(a[1]) : null;
                if (to == null) {
                    say(sender, a.length > 1 ? "general.no-player" : "admin.usage-reset");
                } else {
                    plugin.desk().reset(to.getUniqueId(), a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : null);
                    say(sender, a.length > 2 ? "admin.reset-one" : "admin.reset", "player", a[1], "kit", a.length > 2 ? a[2] : "");
                }
                return;
            }
            case "import":
                imports(sender, a);
                return;
            case "set":
                set(sender, a);
                return;
            case "eco":
                eco(sender, a);
                return;
            case "info":
                info(sender, p, a);
                return;
            default:
                plugin.reloadAll(() -> say(sender, "admin.reloaded"));
        }
    }

    private void bundle(CommandSender sender, Player p, boolean mystery, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        boolean known = mystery ? plugin.bundles().lists().contains(what) : plugin.kits().get(what) != null;
        int amount = number(a, 2);
        OfflinePlayer to = a.length > 3 ? find(a[3]) : p;
        if (what.isEmpty() || amount < 1 || amount > 64) {
            say(sender, mystery ? "admin.usage-mystery" : "admin.usage-bundle");
        } else if (!known) {
            say(sender, "kit.unknown", "kit", what);
        } else if (to == null) {
            say(sender, a.length > 3 ? "general.no-player" : "general.only-players");
        } else {
            String name = to.getName() == null ? a[3] : to.getName();
            say(sender, plugin.claims().bundles(to.getUniqueId(), name, mystery ? "?" + what : what, amount), "kit", what, "player", name);
        }
    }

    private void imports(CommandSender sender, String[] a) {
        plugin.read(() -> { // files, and items made out of them
            Importer importer = plugin.importer();
            if (a.length < 2) {
                List<String> all = importer.sources();
                say(sender, all.isEmpty() ? "import.none" : "import.list", "list", String.join(", ", all));
                return;
            }
            String how = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
            Importer.Mode mode = how.isEmpty() ? Importer.Mode.NEW : how.startsWith("dry") ? Importer.Mode.DRY : how.equals("replace") ? Importer.Mode.REPLACE : null;
            if (mode == null) {
                say(sender, "import.usage");
                return;
            }
            String path = importer.folder(a[1]).getPath();
            say(sender, "import.started", "source", path);
            List<String> report = importer.run(a[1], mode);
            if (report == null) {
                say(sender, "import.not-found", "path", path);
                return;
            }
            // the first line is the sum, the rest is short enough for the chat or goes to the console
            report.forEach(line -> plugin.getLogger().info(line));
            for (int i = 0; i < Math.min(report.size(), sender instanceof Player ? 30 : 0); i++) {
                sender.sendMessage(plugin.messages().get(i == 0 ? "import.sum" : "import.line", "line", report.get(i)));
            }
            say(sender, mode == Importer.Mode.DRY ? "import.dry" : "import.done");
        });
    }

    private void set(CommandSender sender, String[] a) {
        Kit k = a.length > 1 ? plugin.kits().get(a[1]) : null;
        String setting = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
        String kind = SETTINGS.get(setting);
        if (a.length < 4 || k == null || kind == null) {
            say(sender, a.length < 4 ? "admin.usage-set" : k == null ? "kit.unknown" : "admin.unknown-setting", "kit", a.length > 1 ? a[1] : "", "setting", setting,
                    "list", String.join(", ", SETTINGS.keySet()));
            return;
        }
        Object value = read(kind, String.join(" ", Arrays.copyOfRange(a, 3, a.length)));
        if (value == null) {
            say(sender, "admin.not-understood");
            return;
        }
        plugin.read(() -> {
            boolean ok = plugin.edits().kit(k.id, setting, value);
            plugin.kits().load();
            say(sender, ok ? "admin.set" : "admin.not-saved", "kit", k.id, "setting", setting, "value", String.valueOf(value));
        });
    }

    /** Null when it is not what this setting takes. */
    static Object read(String kind, String text) {
        String t = text.trim();
        switch (kind) {
            case "flag":
                return t.equalsIgnoreCase("true") ? Boolean.TRUE : t.equalsIgnoreCase("false") ? Boolean.FALSE : null;
            case "number":
                return t.matches("\\d{1,9}") ? (Object) Integer.parseInt(t) : t.matches("\\d{1,9}[.,]\\d{1,2}") ? Double.parseDouble(t.replace(',', '.')) : null;
            case "time":
                return Span.seconds(t) < 0 ? null : t;
            case "list":
                return t.equals("-") ? new ArrayList<>() : new ArrayList<>(Arrays.asList(t.split("\\s*;\\s*")));
            case "permission":
                return t.equalsIgnoreCase("true") ? (Object) true : t.equalsIgnoreCase("false") ? (Object) false : t.matches("\\S+") ? t : null;
            default:
                return t.equals("-") ? "" : t;
        }
    }

    private void eco(CommandSender sender, String[] a) {
        BuiltInEconomy own = plugin.economy().builtIn();
        String what = a.length > 2 ? a[1].toLowerCase(Locale.ROOT) : "";
        double sum = a.length > 3 && a[3].matches("\\d{1,9}([.,]\\d{1,2})?") ? Double.parseDouble(a[3].replace(',', '.')) : Double.NaN;
        if (!Arrays.asList("give", "take", "set", "get").contains(what) || !what.equals("get") && Double.isNaN(sum)) {
            say(sender, "admin.usage-eco");
            return;
        }
        OfflinePlayer to = find(a[2]);
        if (to == null) {
            say(sender, "general.no-player");
            return;
        }
        boolean ok = what.equals("get") || (what.equals("give") ? own.deposit(to, sum) : what.equals("take") ? own.withdraw(to, sum) : own.set(to, sum));
        say(sender, ok ? "admin.eco" : "admin.eco-failed", "player", a[2], "sum", plugin.money(own, own.balance(to)));
    }

    /** key=value for support, the same in every language. */
    private void info(CommandSender sender, Player p, String[] a) {
        OfflinePlayer to = a.length > 1 ? find(a[1]) : p;
        if (a.length > 1 && to == null) {
            say(sender, "general.no-player");
            return;
        }
        Economy e = plugin.economy().resolve("");
        UUID id = to == null ? new UUID(0, 0) : to.getUniqueId();
        sender.sendMessage("KitFy " + plugin.getDescription().getVersion() + " economy=" + (e == null ? "none" : e.id()) + " kits=" + plugin.kits().all().size() + " ready=" + plugin.kits().ready()
                + (to == null ? "" : " player=" + id + " balance=" + (e == null ? 0 : e.balance(to))) + " " + plugin.desk().describe(id, Clock.now()) + " versions={"
                + plugin.kits().all().stream().map(k -> k.id + "=" + (k.version == null ? "none" : k.version.hash + "/" + k.version.entries.size())).collect(Collectors.joining(",")) + "}");
    }

    // ---------------------------------------------------------------- completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        Player p = sender instanceof Player ? (Player) sender : null;
        boolean admin = sender.hasPermission("kitfy.admin");
        List<String> ids = (admin ? new ArrayList<>(plugin.kits().all()) : plugin.menus().list(p)).stream().map(k -> k.id).collect(Collectors.toList());
        String sub = a[0].toLowerCase(Locale.ROOT);
        List<String> names = Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList());
        if (a.length == 1) {
            out.addAll(ids);
            out.addAll(PLAYER);
            out.addAll(admin ? ADMIN : new ArrayList<>());
        } else if (a.length == 2 && (sub.equals("preview") || sub.equals("claim"))) {
            out.addAll(ids);
        } else if (admin && a.length == 2) {
            if (Arrays.asList("edit", "delete", "bundle", "set").contains(sub)) {
                out.addAll(ids);
            } else if (Arrays.asList("give", "reset", "info").contains(sub)) {
                out.addAll(names);
            } else if (sub.equals("mystery")) {
                out.addAll(plugin.bundles().lists());
            } else if (sub.equals("eco")) {
                out.addAll(Arrays.asList("give", "take", "set", "get"));
            }
        } else if (admin && a.length == 3) {
            if (sub.equals("give") || sub.equals("reset")) {
                out.addAll(ids);
            } else if (sub.equals("set")) {
                out.addAll(SETTINGS.keySet());
            } else if (sub.equals("import")) {
                out.addAll(Arrays.asList("dry", "replace"));
            } else if (sub.equals("eco")) {
                out.addAll(names);
            }
        } else if (admin && a.length == 4 && (sub.equals("bundle") || sub.equals("mystery"))) {
            out.addAll(names);
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(typed)).collect(Collectors.toList());
    }
}
