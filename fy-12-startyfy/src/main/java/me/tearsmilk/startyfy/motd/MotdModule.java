package me.tearsmilk.startyfy.motd;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.hook.Hooks;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Colors;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.util.CachedServerIcon;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the server looks like in the list of servers: two lines, numbers, icon; and the door while it is being worked on. */
public final class MotdModule extends Module implements Listener {

    private static final String CENTRE = "<center>";
    private static final String PASS = "startyfy.motd.maintenance";
    /** The first version of the game that knows more than sixteen colours. */
    private static final int HEX = 735;
    private static final Pattern BLOCK = Pattern.compile("(?m)^maintenance:.*\\R((?:[ \\t].*\\R?|#.*\\R?|\\R)*)");
    private static final Pattern SWITCH = Pattern.compile("(?m)^[ \\t]+enabled:[ \\t]*([^\\s#]+)");

    /** Everything from the file. Never changes once it is in use. */
    private static final class Settings {
        String name = "";
        String version = "";
        boolean always;
        Turns turns = new Turns(Turns.Mode.FIXED, 1, 1);
        Turns icons = turns;
        List<List<String>> motds = Collections.emptyList();
        List<String> hover = Collections.emptyList();
        int line;
        /** 0 = as the server says, -1 = one more than are here. */
        int max;
        int add;
        boolean hide;
        boolean closed;
        List<String> closedMotd = Collections.emptyList();
        String closedVersion = "";
        String kick = "";
        List<String> allowed = Collections.emptyList();

        String shownVersion() {
            return closed && !closedVersion.isEmpty() ? closedVersion : version;
        }
    }

    private volatile Settings settings = new Settings();
    /** The same with the placeholders of other plugins filled in, once a second: they are not made for the network threads. */
    private volatile Settings filled = settings;
    private volatile List<CachedServerIcon> icons = Collections.emptyList();
    private volatile Widths widths;
    private volatile int reading;
    /** What the server had before players.limit-joins; -1 = untouched. */
    private int before = -1;
    private volatile long told;

    public MotdModule(StartyFyPlugin plugin) {
        super(plugin, "motd", "MiniMOTD", "ServerListPlus", "AdvancedServerList", "Maintenance");
    }

    // ---------------------------------------------------------------- settings

    private Turns turns(Problems problems, String path) {
        String word = conf().getString(path + "mode");
        Turns.Mode mode = Turns.mode(word);
        if (mode == null) {
            problems.add("modules/motd.yml", path + "mode: random, rotate, fixed - " + word);
            mode = Turns.Mode.RANDOM;
        }
        return new Turns(mode, conf().getInt(path + "seconds"), conf().getInt(path + "fixed"));
    }

    /** One motd: a list of lines, or one text. The game shows two lines. */
    static List<String> two(Object motd) {
        List<String> out = new ArrayList<>();
        if (motd instanceof List) {
            ((List<?>) motd).forEach(l -> out.add(l == null ? "" : String.valueOf(l)));
        } else if (motd != null) {
            out.addAll(Arrays.asList(String.valueOf(motd).split("\n")));
        }
        return out.size() > 2 ? new ArrayList<>(out.subList(0, 2)) : out;
    }

    @Override
    protected void reload(Problems problems) {
        Settings s = new Settings();
        s.name = conf().getString("name");
        s.version = conf().getString("version.text");
        s.always = "always".equalsIgnoreCase(conf().getString("version.show"));
        s.turns = turns(problems, "");
        s.icons = turns(problems, "icons.");
        s.motds = new ArrayList<>();
        List<?> list = conf().getList("motds");
        for (Object motd : list == null ? Collections.emptyList() : list) {
            s.motds.add(two(motd));
        }
        s.line = Math.max(50, conf().getInt("line-width"));
        s.hover = conf().getStringList("players.hover");
        String max = String.valueOf(conf().get("players.max")).replace(" ", "").toLowerCase(Locale.ROOT);
        if (max.equals("online+1")) {
            s.max = -1;
        } else if (max.matches("\\d{1,7}")) {
            s.max = Integer.parseInt(max);
        } else {
            problems.add("modules/motd.yml", "players.max: 100, online+1, 0 - " + max);
        }
        s.add = conf().getInt("players.add");
        s.hide = conf().getBoolean("players.hide");
        s.closed = conf().getBoolean("maintenance.enabled");
        s.closedMotd = two(conf().get("maintenance.motd"));
        s.closedVersion = conf().getString("maintenance.version");
        s.kick = conf().getString("maintenance.kick");
        s.allowed = new ArrayList<>();
        conf().getStringList("maintenance.allow").forEach(n -> s.allowed.add(n.toLowerCase(Locale.ROOT)));
        settings = s;
        fill();
        limit(conf().getBoolean("players.limit-joins"), s.max, problems);
        int turn = ++reading;
        plugin.work(() -> readIcons(turn));
    }

    /** The real number of places follows the shown one, or goes back to what it was. */
    private void limit(boolean on, int max, Problems problems) {
        if (on && max <= 0) {
            problems.add("modules/motd.yml", "players.limit-joins: players.max " + max);
        }
        int want = on && max > 0 ? max : before;
        if (want < 0 || want == Bukkit.getMaxPlayers()) {
            before = on ? before : -1;
            return;
        }
        int was = Bukkit.getMaxPlayers();
        try {
            Bukkit.getServer().getClass().getMethod("setMaxPlayers", int.class).invoke(Bukkit.getServer(), want);
            before = !on || max <= 0 ? -1 : before < 0 ? was : before;
        } catch (ReflectiveOperationException e) {
            if (problems != null) {
                problems.add("modules/motd.yml", "players.limit-joins: " + plugin.messages().raw("motd.no-limit", "set max-players in server.properties"));
            }
        }
    }

    private File folder() {
        return new File(plugin.getDataFolder(), "icons");
    }

    private void readIcons(int turn) {
        File[] files = folder().listFiles(f -> f.isFile() && !f.getName().startsWith("."));
        List<CachedServerIcon> out = new ArrayList<>();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                try {
                    out.add(Bukkit.loadServerIcon(IconFile.read(f)));
                } catch (Exception e) { // what loadServerIcon throws
                    plugin.getLogger().warning(plugin.messages().raw("motd.bad-icon", "icons/{file}: {error}").replace("{file}", f.getName()).replace("{error}", String.valueOf(e.getMessage())));
                }
            }
        }
        if (turn == reading) { // otherwise a later reload is reading them too
            icons = out;
        }
    }

    // ---------------------------------------------------------------- on and off

    @Override
    protected void enable() {
        try {
            widths = new Widths(plugin.getResource("font-widths.txt"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        if (!folder().isDirectory() && !folder().mkdirs()) {
            plugin.getLogger().warning("The folder icons could not be made");
        }
        listen(this);
        every(20L, this::fill);
        command("motd").run(this::command).complete((s, a) -> a.length == 1 ? Arrays.asList("reload", "maintenance")
                : a.length == 2 && a[0].equalsIgnoreCase("maintenance") ? Arrays.asList("on", "off") : Collections.emptyList());
        if (settings.closed) {
            plugin.getLogger().warning(plugin.messages().raw("motd.closed-log", "Maintenance is on. End it: /motd maintenance off"));
        }
    }

    private void command(CommandSender sender, String[] a) {
        String word = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (word.isEmpty()) {
            preview(sender);
        } else if (word.equals("reload")) {
            plugin.sched().global(() -> {
                int problems = plugin.reloadAll().size();
                plugin.messages().send(sender, problems == 0 ? "starty.reloaded" : "starty.reloaded-problems", "count", String.valueOf(problems));
            });
        } else if (word.equals("maintenance") && a.length == 1) {
            plugin.messages().send(sender, settings.closed ? "motd.closed-now" : "motd.open-now");
        } else if (word.equals("maintenance") && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off"))) {
            plugin.sched().global(() -> close(sender, a[1].equalsIgnoreCase("on")));
        } else {
            plugin.messages().send(sender, "command.usage", "usage", "/" + plugin.messages().raw("usage.motd", "motd").replace("{label}", "motd"));
        }
    }

    @Override
    protected void disable() {
        limit(false, 0, null);
    }

    /** maintenance.enabled in the text of the file, everything else stays; null when it is not there. */
    static String switched(String text, boolean on) {
        Matcher block = BLOCK.matcher(text);
        if (!block.find()) {
            return null;
        }
        Matcher m = SWITCH.matcher(text).region(block.start(1), block.end(1));
        return m.find() ? text.substring(0, m.start(1)) + on + text.substring(m.end(1)) : null;
    }

    private void close(CommandSender sender, boolean on) {
        File file = new File(plugin.getDataFolder(), "modules/motd.yml");
        try {
            String text = switched(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), on);
            if (text == null) {
                throw new IOException("there is no line maintenance: enabled:");
            }
            SafeFile.write(file, text);
        } catch (IOException e) {
            plugin.trouble("modules/motd.yml", e);
            plugin.messages().send(sender, "command.error");
            return;
        }
        plugin.reloadAll();
        plugin.messages().send(sender, settings.closed ? "motd.closed-now" : "motd.open-now");
    }

    // ---------------------------------------------------------------- texts

    private static List<String> fill(List<String> lines) {
        List<String> out = new ArrayList<>();
        lines.forEach(l -> out.add(Hooks.glyphs(Hooks.placeholders(null, l))));
        return out;
    }

    /** On the global thread. */
    private void fill() {
        Settings s = settings;
        Settings f = new Settings();
        f.name = s.name;
        f.version = Hooks.placeholders(null, s.version);
        f.always = s.always;
        f.turns = s.turns;
        f.icons = s.icons;
        f.motds = new ArrayList<>();
        s.motds.forEach(m -> f.motds.add(fill(m)));
        f.hover = fill(s.hover);
        f.line = s.line;
        f.max = s.max;
        f.add = s.add;
        f.hide = s.hide;
        f.closed = s.closed;
        f.closedMotd = fill(s.closedMotd);
        f.closedVersion = Hooks.placeholders(null, s.closedVersion);
        filled = f;
    }

    private static String words(Settings s, String line, int online, int max) {
        return Colors.parse(line.replace("{name}", s.name).replace("{version}", s.version).replace("{online}", String.valueOf(online)).replace("{max}", String.valueOf(max)));
    }

    /** The lines of now with section signs. */
    private List<String> motd(Settings s, int online, int max) {
        List<String> out = new ArrayList<>();
        List<String> lines = s.closed ? s.closedMotd : s.motds.isEmpty() ? Collections.emptyList() : s.motds.get(s.turns.pick(s.motds.size(), System.currentTimeMillis()));
        for (String line : lines) {
            out.add(line.startsWith(CENTRE) ? widths.centre(words(s, line.substring(CENTRE.length()), online, max), s.line) : words(s, line, online, max));
        }
        return out;
    }

    private static int max(Settings s, int online, int real) {
        return s.max < 0 ? online + 1 : s.max == 0 ? real : s.max;
    }

    /** The number of places the list of servers shows now. Any thread. */
    public int shownMax() {
        Settings s = filled;
        return max(s, Math.max(0, Bukkit.getOnlinePlayers().size() + s.add), Bukkit.getMaxPlayers());
    }

    private void preview(CommandSender to) {
        Settings s = filled;
        int online = Math.max(0, Bukkit.getOnlinePlayers().size() + s.add);
        int max = max(s, online, Bukkit.getMaxPlayers());
        plugin.messages().send(to, "motd.preview", "online", s.hide ? "???" : String.valueOf(online), "max", s.hide ? "???" : String.valueOf(max),
                "version", s.shownVersion(), "icons", String.valueOf(icons.size()));
        motd(s, online, max).forEach(to::sendMessage);
        if (s.closed) {
            plugin.messages().send(to, "motd.closed-now");
        }
    }

    // ---------------------------------------------------------------- the network threads

    @EventHandler(priority = EventPriority.HIGH)
    public void onPing(ServerListPingEvent event) {
        try {
            answer(event, filled);
        } catch (RuntimeException | LinkageError e) { // whatever is not done yet stays as without this plugin
            long now = System.currentTimeMillis();
            if (now - told > 600_000) {
                told = now;
                plugin.trouble("The answer for the list of servers", e);
            }
        }
    }

    private void answer(ServerListPingEvent event, Settings s) {
        Answer paper = Answer.of(event);
        int online = Math.max(0, event.getNumPlayers() + (paper == null ? 0 : s.add));
        int max = max(s, online, event.getMaxPlayers());
        event.setMaxPlayers(max);
        List<String> motd = motd(s, online, max);
        if (!motd.isEmpty()) {
            String text = String.join("\n\u00a7r", motd);
            int client = paper == null ? -1 : paper.client();
            event.setMotd(client > 0 && client < HEX ? Plain.of(text) : text);
        }
        List<CachedServerIcon> all = icons;
        if (!all.isEmpty()) {
            event.setServerIcon(all.get(s.icons.pick(all.size(), System.currentTimeMillis())));
        }
        if (paper == null) {
            return;
        }
        if (s.add != 0) {
            paper.online(online);
        }
        String version = s.shownVersion();
        if (!version.isEmpty()) {
            paper.version(Plain.of(words(s, version, online, max)));
            if (s.always || s.closed && !s.closedVersion.isEmpty()) {
                paper.otherVersion();
            }
        }
        if (s.hide) {
            paper.hidePlayers();
        } else if (!s.hover.isEmpty()) {
            List<String> lines = new ArrayList<>();
            s.hover.forEach(l -> lines.add(Plain.of(words(s, l, online, max))));
            paper.hover(lines);
        }
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        Settings s = settings;
        if (s.closed && event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED && !s.allowed.contains(event.getName().toLowerCase(Locale.ROOT)) && !Pass.has(event.getUniqueId(), PASS)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Colors.parse(s.kick.replace("{name}", s.name)));
        }
    }
}
