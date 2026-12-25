package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** /world */
final class WorldCommands {

    private static final List<String> WORDS = Arrays.asList("list", "tp", "spawn", "menu", "info", "create", "import", "load", "unload", "delete", "clone", "set", "rule", "setspawn", "portal", "link");
    /** These are for everybody who may use the command at all. */
    private static final List<String> OPEN = Arrays.asList("list", "tp", "spawn");

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final WorldMenu menu;
    /** Names whose folders are being worked on. */
    private final Set<String> busy = ConcurrentHashMap.newKeySet();

    WorldCommands(WorldsModule worlds, StartyFyPlugin plugin) {
        this.worlds = worlds;
        this.plugin = plugin;
        this.menu = new WorldMenu(worlds, plugin, this);
    }

    void register() {
        worlds.cmd("world", "worlds", "мир", "миры").perm("startyfy.worlds.use").run(this::run).complete(this::words);
    }

    static boolean admin(CommandSender s) {
        return s.hasPermission("startyfy.worlds.admin");
    }

    private void tell(CommandSender s, String key, String... values) {
        plugin.messages().send(s, key, values);
    }

    private static String need(String[] a, int i) {
        if (a.length <= i) {
            throw new Commands.Usage();
        }
        return a[i];
    }

    private void run(CommandSender s, String[] a) {
        String word = a.length == 0 ? s instanceof Player ? "menu" : "list" : a[0].toLowerCase(Locale.ROOT);
        if (word.equals("menu") && s instanceof Player) {
            menu.list((Player) s, 0);
            return;
        }
        if (!WORDS.contains(word) || word.equals("menu")) {
            throw new Commands.Usage();
        }
        if (!OPEN.contains(word) && !admin(s)) {
            tell(s, "command.no-permission", "permission", "startyfy.worlds.admin");
            return;
        }
        String[] rest = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        if (word.equals("portal") || word.equals("link")) {
            worlds.portals().commands().run(s, word, rest);
            return;
        }
        if (word.equals("tp") || word.equals("spawn")) {
            travel(s, word, rest);
        } else { // the list and the server's worlds belong to the global thread
            Location at = s instanceof Player ? ((Player) s).getLocation() : null;
            String[] name = rest;
            if (word.equals("set") || word.equals("rule") || word.equals("list") || word.equals("create")) {
                need(a, word.equals("list") ? 0 : 1);
            } else if (rest.length == 0) {
                if (at == null) {
                    throw new Commands.Usage();
                }
                name = new String[] {at.getWorld().getName()};
            }
            String[] args = name;
            plugin.sched().global(() -> {
                try {
                    worlds.fresh();
                    admin(s, word, args, at);
                } catch (Commands.Usage e) {
                    tell(s, "command.usage", "usage", "/" + plugin.messages().raw("usage.world", "world").replace("{label}", "world"));
                } catch (IOException | RuntimeException e) {
                    plugin.trouble("/world " + word, e);
                    tell(s, "command.error");
                }
            });
        }
    }

    // ---------------------------------------------------------------- going there

    private void travel(CommandSender s, String word, String[] a) {
        Player who = s instanceof Player ? (Player) s : null;
        if (a.length > 1) {
            if (!s.hasPermission("startyfy.worlds.others")) {
                tell(s, "command.no-permission", "permission", "startyfy.worlds.others");
                return;
            }
            who = Bukkit.getPlayerExact(a[1]);
            if (who == null) {
                tell(s, "worlds.no-player", "name", Messages.literal(a[1]));
                return;
            }
        }
        if (who == null || word.equals("tp") && a.length == 0) {
            throw new Commands.Usage();
        }
        Realm r = worlds.get(a.length == 0 ? who.getWorld().getName() : a[0]);
        if (r == null || r.on(Setting.HIDDEN) && !admin(s)) {
            tell(s, "worlds.unknown", "world", Messages.literal(a[0]));
            return;
        }
        World w = worlds.world(r);
        if (w == null) {
            tell(s, worlds.folia() && r.kind != null ? "worlds.after-restart" : "worlds.not-loaded", "world", r.alias());
            return;
        }
        Player p = who;
        plugin.sched().with(p, () -> worlds.go(p, r, worlds.spawn(r)));
        if (p != s) {
            tell(s, "worlds.sent", "name", p.getName(), "world", r.alias());
        }
    }

    // ---------------------------------------------------------------- the rest, on the global thread

    private void admin(CommandSender s, String word, String[] a, Location at) throws IOException {
        if (word.equals("list")) {
            list(s);
            return;
        }
        if (word.equals("create")) {
            Kind k = a.length > 1 ? Kind.of(a[1]) : Kind.NORMAL;
            if (k == null) {
                tell(s, "worlds.bad-kind", "kind", Messages.literal(a[1]), "kinds", kinds());
            } else {
                create(s, a[0], k, a.length > 2 && !a[2].equals("-") ? a[2] : null, a.length > 3 ? a[3] : null);
            }
            return;
        }
        if (word.equals("import")) {
            Kind k = a.length > 1 ? Kind.of(a[1]) : null;
            if (a.length > 1 && k == null) {
                tell(s, "worlds.bad-kind", "kind", Messages.literal(a[1]), "kinds", kinds());
            } else {
                bring(s, a[0], k, a.length > 2 ? a[2] : a[0]);
            }
            return;
        }
        Realm r = worlds.get(a[0]);
        if (r == null) {
            tell(s, "worlds.unknown", "world", Messages.literal(a[0]));
            return;
        }
        switch (word) {
            case "info": info(s, r); return;
            case "load": load(s, r); return;
            case "unload": unload(s, r); return;
            case "delete": delete(s, r, a.length > 1 && a[a.length - 1].equalsIgnoreCase("confirm"), Arrays.stream(a).skip(1).noneMatch("nobackup"::equalsIgnoreCase)); return;
            case "clone": copy(s, r, need(a, 1)); return;
            case "set": set(s, r, need(a, 1), a.length > 2 ? String.join(" ", Arrays.copyOfRange(a, 2, a.length)) : null); return;
            case "rule": rule(s, r, need(a, 1), a.length > 2 ? a[2] : null); return;
            default:
                if (at == null || at.getWorld() != worlds.world(r)) {
                    tell(s, "worlds.stand-there", "world", r.alias());
                } else {
                    worlds.spawn(r, at);
                    worlds.add(r);
                    tell(s, "worlds.spawn-set", "world", r.alias());
                }
        }
    }

    static String kinds() {
        StringBuilder b = new StringBuilder();
        for (Kind k : Kind.values()) {
            b.append(b.length() == 0 ? "" : ", ").append(k.id());
        }
        return b.toString();
    }

    private void list(CommandSender s) {
        tell(s, "worlds.list-head");
        for (Realm r : visible(admin(s))) {
            World w = worlds.world(r);
            tell(s, "worlds.list-line", "name", r.name, "world", r.alias(), "state", state(r), "players", String.valueOf(w == null ? 0 : w.getPlayers().size()));
        }
    }

    /** The worlds of the server first, then ours. */
    List<Realm> visible(boolean all) {
        List<Realm> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            Realm r = worlds.of(w);
            if (r.kind != null || !w.getName().contains("_startyfy_")) { // else deleted: Folia before 26.1 keeps it, empty
                out.add(r);
            }
        }
        for (Realm r : worlds.all()) {
            if (!out.contains(r) && r.kind != null) {
                out.add(r);
            }
        }
        out.removeIf(r -> r == null || !all && (r.on(Setting.HIDDEN) || worlds.world(r) == null));
        return out;
    }

    String state(Realm r) {
        return plugin.messages().raw(busy.contains(r.name) ? "worlds.state.busy" : worlds.world(r) != null ? "worlds.state.loaded" : worlds.folia() ? "worlds.state.restart" : "worlds.state.unloaded", "");
    }

    private void info(CommandSender s, Realm r) {
        World w = worlds.world(r);
        tell(s, "worlds.info", "name", r.name, "world", r.alias(), "state", state(r), "server", r.world, "kind", kind(r), "seed", w == null ? "-" : String.valueOf(w.getSeed()),
                "players", String.valueOf(w == null ? 0 : w.getPlayers().size()), "folder", Messages.literal(worlds.map(r).getPath()));
        StringBuilder set = new StringBuilder();
        for (Setting x : Setting.values()) {
            if (r.get(x) != null) {
                set.append(set.length() == 0 ? "" : ", ").append(x.id()).append(": ").append(r.get(x));
            }
        }
        r.rules.forEach((k, v) -> set.append(set.length() == 0 ? "" : ", ").append(k).append(": ").append(v));
        tell(s, "worlds.info-set", "settings", set.length() == 0 ? "-" : Messages.literal(set.toString()));
    }

    String kind(Realm r) {
        World w = worlds.world(r);
        return plugin.messages().raw("worlds.kind." + (r.kind != null ? r.kind.id() : w == null || w.getEnvironment() == World.Environment.NORMAL ? "normal"
                : w.getEnvironment() == World.Environment.NETHER ? "nether" : "end"), "");
    }

    /** Whether a new world may have this name; tells why not. */
    private boolean free(CommandSender s, String name) {
        if (!WorldsModule.NAME.matcher(name).matches()) {
            tell(s, "worlds.bad-name");
        } else if (worlds.get(name) != null || busy.contains(name)) {
            tell(s, "worlds.exists", "world", name);
        } else {
            return true;
        }
        return false;
    }

    private static Long seed(String typed) {
        if (typed == null) {
            return null;
        }
        try {
            return Long.parseLong(typed);
        } catch (NumberFormatException e) {
            return (long) typed.hashCode(); // like the game
        }
    }

    boolean create(CommandSender s, String typed, Kind k, String seed, String generator) throws IOException {
        String name = typed.toLowerCase(Locale.ROOT);
        if (!free(s, name)) {
            return false;
        }
        Realm r = new Realm(name, worlds.serverName(name), k, worlds.folia() ? null : seed(seed), generator);
        r.fresh = true;
        if (worlds.map(r).exists()) {
            tell(s, "worlds.folder-exists", "world", name);
            return false;
        }
        if (worlds.folia()) {
            if (worlds.breaks(k)) {
                tell(s, "worlds.folia-old");
                return false;
            }
            if (generator != null) {
                tell(s, "worlds.folia-generator");
                return false;
            }
            worlds.declare(r);
            worlds.add(r);
            if (seed != null) {
                tell(s, "worlds.folia-seed");
            }
            restart(s, "worlds.folia-created", name);
            return true;
        }
        tell(s, "worlds.creating", "world", name);
        plugin.sched().globalLater(() -> made(s, r, "worlds.created"), 1L); // the text goes out before the server stands still
        return true;
    }

    private void made(CommandSender s, Realm r, String text) {
        if (worlds.make(r) == null) {
            tell(s, "worlds.failed", "world", r.name);
            return;
        }
        try {
            worlds.add(r);
        } catch (IOException e) {
            plugin.trouble("data/worlds.yml", e);
        }
        tell(s, text, "world", r.name);
    }

    private void restart(CommandSender s, String key, String name) {
        tell(s, key, "world", name);
        tell(s, "worlds.restart-now");
    }

    private void bring(CommandSender s, String typed, Kind kind, String as) throws IOException {
        File from = worlds.folder(typed);
        File map = from == null ? null : Folders.map(from);
        if (map == null) {
            tell(s, "worlds.no-folder", "folder", Messages.literal(typed));
            return;
        }
        for (World w : Bukkit.getWorlds()) {
            if (from.getCanonicalFile().equals(w.getWorldFolder().getCanonicalFile())) {
                tell(s, "worlds.exists", "world", w.getName());
                return;
            }
        }
        String name = as.toLowerCase(Locale.ROOT);
        if (!free(s, name)) {
            return;
        }
        Kind k = kind != null ? kind : map.getPath().contains("DIM-1") || map.getName().contains("nether") ? Kind.NETHER : map.getPath().contains("DIM1") || map.getName().contains("the_end") ? Kind.END : Kind.NORMAL;
        if (worlds.breaks(k)) {
            tell(s, "worlds.folia-old");
        } else if (worlds.folia()) {
            Realm r = new Realm(name, worlds.serverName(name), k, null, null);
            worlds.declare(r);
            worlds.chores().copy(map, worlds.map(r));
            worlds.add(r);
            restart(s, "worlds.folia-imported", name);
        } else if (worlds.together()) { // the server does not look into its own folder any more
            Realm r = new Realm(name, name, k, null, null);
            File into = worlds.map(r);
            if (into.exists()) {
                tell(s, "worlds.folder-exists", "world", name);
                return;
            }
            busy.add(name);
            tell(s, "worlds.cloning", "world", name);
            plugin.work(() -> {
                try {
                    Folders.copy(map, into, false);
                    plugin.sched().global(() -> {
                        busy.remove(name);
                        made(s, r, "worlds.imported");
                    });
                } catch (IOException e) {
                    busy.remove(name);
                    plugin.trouble("The copy of " + map, e);
                    tell(s, "worlds.failed", "world", name);
                }
            });
        } else if (!typed.equals(name) && !as.equals(typed)) {
            tell(s, "worlds.import-name");
        } else {
            Realm r = new Realm(name, typed, k, null, null);
            tell(s, "worlds.creating", "world", name);
            plugin.sched().globalLater(() -> made(s, r, "worlds.imported"), 1L);
        }
    }

    private void load(CommandSender s, Realm r) {
        if (worlds.world(r) != null) {
            tell(s, "worlds.loaded-already", "world", r.alias());
        } else if (worlds.folia()) {
            restart(s, "worlds.after-restart", r.alias());
        } else if (!busy.contains(r.name)) {
            tell(s, "worlds.creating", "world", r.alias());
            plugin.sched().globalLater(() -> made(s, r, "worlds.loaded"), 1L);
        }
    }

    /** Paper: everybody out, saved, closed. @param then gets true when the world is gone */
    private void close(CommandSender s, Realm r, java.util.function.Consumer<Boolean> then) {
        World w = worlds.world(r);
        if (w == null) {
            then.accept(true);
            return;
        }
        for (Player p : w.getPlayers()) {
            tell(p, "worlds.closing", "world", r.alias());
            me.tearsmilk.startyfy.util.Compat.teleport(p, worlds.exit(w));
        }
        plugin.sched().globalLater(() -> {
            boolean ok = w.getPlayers().isEmpty() && Bukkit.unloadWorld(w, true);
            if (!ok) {
                tell(s, "worlds.not-closed", "world", r.alias());
            }
            then.accept(ok);
        }, 10L);
    }

    private void unload(CommandSender s, Realm r) {
        if (r.kind == null) {
            tell(s, "worlds.of-server", "world", r.alias());
        } else if (worlds.folia()) {
            tell(s, "worlds.folia-unload");
        } else if (!busy.contains(r.name)) {
            close(s, r, ok -> {
                if (ok) {
                    tell(s, "worlds.unloaded", "world", r.alias());
                }
            });
        }
    }

    private void delete(CommandSender s, Realm r, boolean sure, boolean keep) throws IOException {
        if (r.kind == null) {
            tell(s, "worlds.of-server", "world", r.alias());
            return;
        }
        if (!sure) {
            tell(s, keep ? "worlds.delete-sure" : "worlds.delete-sure-forever", "world", r.name);
            return;
        }
        File folder = worlds.map(r);
        if (worlds.folia()) {
            worlds.chores().forget(folder); // a copy that has not been made yet
            if (folder.exists()) {
                worlds.chores().remove(folder, keep);
            }
            boolean was = worlds.world(r) != null;
            worlds.remove(r);
            if (was) {
                restart(s, worlds.together() ? "worlds.folia-deleted" : "worlds.folia-emptied", r.name);
            } else {
                tell(s, "worlds.deleted", "world", r.name);
            }
            return;
        }
        if (!busy.add(r.name)) {
            return;
        }
        close(s, r, ok -> {
            if (!ok) {
                busy.remove(r.name);
                return;
            }
            try {
                worlds.remove(r);
            } catch (IOException e) {
                plugin.trouble("data/worlds.yml", e);
            }
            File all = new File(Bukkit.getWorldContainer(), r.world).isDirectory() ? new File(Bukkit.getWorldContainer(), r.world) : folder;
            plugin.work(() -> {
                try {
                    if (all.exists()) {
                        worlds.chores().put(all, keep, plugin.getLogger()::info);
                    }
                    tell(s, keep ? "worlds.deleted-kept" : "worlds.deleted", "world", r.name);
                } catch (IOException e) {
                    plugin.trouble("The folder " + all + " could not be removed", e);
                    tell(s, "worlds.folder-stays", "folder", all.getName());
                } finally {
                    busy.remove(r.name);
                }
            });
        });
    }

    private void copy(CommandSender s, Realm r, String typed) throws IOException {
        String name = typed.toLowerCase(Locale.ROOT);
        if (!free(s, name)) {
            return;
        }
        World w = worlds.world(r);
        Kind k = r.kind != null ? r.kind : w == null || w.getEnvironment() == World.Environment.NORMAL ? Kind.NORMAL : w.getEnvironment() == World.Environment.NETHER ? Kind.NETHER : Kind.END;
        Realm to = new Realm(name, worlds.serverName(name), k, r.seed != null || w == null ? r.seed : (Long) w.getSeed(), r.generator);
        to.settings.putAll(r.settings);
        to.settings.remove(Setting.ALIAS);
        to.rules.putAll(r.rules);
        File from = worlds.map(r);
        File into = worlds.map(to);
        if (into.exists()) {
            tell(s, "worlds.folder-exists", "world", name);
            return;
        }
        if (worlds.breaks(k)) {
            tell(s, "worlds.folia-old");
            return;
        }
        if (worlds.folia()) {
            worlds.declare(to);
            worlds.chores().copy(from, into);
            worlds.add(to);
            restart(s, "worlds.folia-cloned", name);
            return;
        }
        busy.add(name);
        tell(s, "worlds.cloning", "world", name);
        if (w != null) {
            w.save();
        }
        File all = new File(Bukkit.getWorldContainer(), r.world);
        plugin.sched().globalLater(() -> plugin.work(() -> {
            try {
                File level = new File(all, "level.dat");
                Folders.copy(level.isFile() ? all : from, into, false);
                if (level.isFile()) {
                    java.nio.file.Files.copy(level.toPath(), new File(into, "level.dat").toPath());
                }
                plugin.sched().global(() -> {
                    busy.remove(name);
                    made(s, to, "worlds.cloned");
                });
            } catch (IOException e) {
                busy.remove(name);
                plugin.trouble("The copy of " + r.name, e);
                tell(s, "worlds.failed", "world", name);
            }
        }), 40L);
    }

    // ---------------------------------------------------------------- settings

    void set(CommandSender s, Realm r, String key, String value) throws IOException {
        Setting what = Setting.of(key);
        if (what == null) {
            tell(s, "worlds.bad-setting", "setting", Messages.literal(key));
            return;
        }
        if (value == null) {
            tell(s, "worlds.setting", "world", r.alias(), "setting", what.id(), "value", r.get(what) == null ? "-" : r.get(what));
            return;
        }
        if (value.equalsIgnoreCase("none") || value.equals("-")) {
            r.settings.remove(what);
        } else {
            String v = what.parse(value);
            if (what == Setting.RESPAWN && worlds.get(value) == null) {
                v = null;
            }
            if (v == null) {
                tell(s, "worlds.bad-value", "value", Messages.literal(value), "setting", what.id(), "choices", what.choices.isEmpty() ? hint(what) : String.join(", ", what.choices));
                return;
            }
            r.settings.put(what, v);
        }
        worlds.add(r);
        worlds.apply(r);
        worlds.players(r).forEach(p -> plugin.sched().entity(p, () -> worlds.keeper().dress(p)));
        tell(s, "worlds.setting", "world", r.alias(), "setting", what.id(), "value", r.get(what) == null ? "-" : r.get(what));
    }

    String hint(Setting what) {
        return plugin.messages().raw("worlds.hint." + what.id(), "");
    }

    void rule(CommandSender s, Realm r, String rule, String value) throws IOException {
        World w = worlds.world(r);
        if (w == null) {
            tell(s, "worlds.not-loaded", "world", r.alias());
            return;
        }
        String here = Rules.here(w, rule);
        if (here == null) {
            tell(s, "worlds.bad-rule", "rule", Messages.literal(rule));
            return;
        }
        if (value != null) {
            String before = w.getGameRuleValue(here);
            boolean number = before != null && !before.equals("true") && !before.equals("false");
            boolean fits = number ? value.matches("-?\\d{1,9}") : value.equals("true") || value.equals("false");
            if (!fits || !w.setGameRuleValue(here, value)) {
                tell(s, "worlds.bad-value", "value", Messages.literal(value), "setting", here, "choices", number ? "0, 1, 2..." : "true, false");
                return;
            }
            r.rules.keySet().removeIf(k -> Rules.names(k).stream().anyMatch(n -> n.equalsIgnoreCase(here.replaceFirst("^minecraft:", ""))));
            r.rules.put(here.replaceFirst("^minecraft:", ""), value);
            worlds.add(r);
        }
        tell(s, "worlds.setting", "world", r.alias(), "setting", here, "value", String.valueOf(w.getGameRuleValue(here)));
    }

    // ---------------------------------------------------------------- tab

    private Collection<String> words(CommandSender s, String[] a) {
        boolean admin = admin(s);
        if (a.length == 1) {
            return admin ? WORDS : OPEN;
        }
        String word = a[0].toLowerCase(Locale.ROOT);
        if (!WORDS.contains(word) || !admin && !OPEN.contains(word)) {
            return Collections.emptyList();
        }
        if (word.equals("portal") || word.equals("link")) {
            return worlds.portals().commands().complete(word, Arrays.copyOfRange(a, 1, a.length));
        }
        if (a.length == 2) {
            if (word.equals("create") || word.equals("list")) {
                return Collections.emptyList();
            }
            List<String> out = new ArrayList<>();
            if (word.equals("import")) {
                File[] all = Bukkit.getWorldContainer().listFiles(f -> f.isDirectory() && Bukkit.getWorld(f.getName()) == null && new File(f, "level.dat").exists());
                for (File f : all == null ? new File[0] : all) {
                    out.add(f.getName());
                }
                return out;
            }
            visible(admin).forEach(r -> out.add(r.name));
            return out;
        }
        if (word.equals("create") || word.equals("import")) {
            return a.length == 3 ? Arrays.asList(kinds().split(", ")) : Collections.emptyList();
        }
        if (word.equals("tp") || word.equals("spawn")) {
            return a.length == 3 && s.hasPermission("startyfy.worlds.others") ? null : Collections.emptyList();
        }
        if (word.equals("delete")) {
            return Arrays.asList("confirm", "nobackup");
        }
        Realm r = worlds.get(a[1]);
        if (word.equals("set")) {
            if (a.length == 3) {
                List<String> out = new ArrayList<>();
                for (Setting x : Setting.values()) {
                    out.add(x.id());
                }
                return out;
            }
            Setting x = Setting.of(a[2]);
            List<String> out = new ArrayList<>(x == null ? Collections.emptyList() : x.choices);
            if (x == Setting.RESPAWN) {
                visible(true).forEach(w -> out.add(w.name));
            }
            out.add("none");
            return a.length == 4 ? out : Collections.emptyList();
        }
        if (word.equals("rule") && r != null && worlds.world(r) != null) {
            return a.length == 3 ? Arrays.asList(worlds.world(r).getGameRules()) : Arrays.asList("true", "false");
        }
        return Collections.emptyList();
    }
}
