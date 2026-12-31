package me.tearsmilk.startyfy.tab;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.hook.Ranks;
import me.tearsmilk.startyfy.hook.Yumi;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.net.TeamPackets;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The list of players, names above heads and the board at the side. */
public final class TabModule extends Module implements Listener {

    /** How a player is shown to others. Never changes. */
    private static final class Look {
        final String name;
        final String team;
        final String prefix;
        final String suffix;
        final int color;

        Look(String name, String team, String prefix, String suffix, int color) {
            this.name = name;
            this.team = team;
            this.prefix = prefix;
            this.suffix = suffix;
            this.color = color;
        }

        boolean same(Look l) {
            return l != null && team.equals(l.team) && prefix.equals(l.prefix) && suffix.equals(l.suffix) && color == l.color;
        }
    }

    /** What the game of one player was told. Only on his thread. */
    static final class Told {
        String claims;
        long claimsAt;
        final Map<UUID, Look> looks = new HashMap<>();
        String head = "";
        String list = "";
        String title;
        List<String> lines = Collections.emptyList();
    }

    /** A group of tab.yml, for servers without a plugin for groups. */
    private static final class Group {
        final String id;
        final String title;
        final String prefix;
        final String suffix;

        Group(String id, String title, String prefix, String suffix) {
            this.id = id;
            this.title = title;
            this.prefix = prefix;
            this.suffix = suffix;
        }
    }

    private static final String BOARD = "sf_board";
    private static final String GROUP = "startyfy.group.";

    private final Map<UUID, Look> looks = new ConcurrentHashMap<>();
    private final Map<UUID, Told> told = new ConcurrentHashMap<>();
    private final Set<UUID> noBoard = ConcurrentHashMap.newKeySet();
    private volatile long step;

    private volatile List<String> headers = Collections.emptyList();
    private volatile List<String> footers = Collections.emptyList();
    private volatile String listName;
    private volatile boolean names;
    private volatile String namePrefix;
    private volatile String nameSuffix;
    private volatile List<String> order = Collections.emptyList();
    private volatile boolean board;
    private volatile List<String> titles = Collections.emptyList();
    private volatile List<String> lines = Collections.emptyList();
    private volatile Set<String> quiet = Collections.emptySet();
    private volatile List<String> hideEmpty = Collections.emptyList();
    private volatile int every;
    private volatile List<Group> groups = Collections.emptyList();
    private volatile Group nobody = new Group("", "", "", "");
    private volatile Facts facts;

    public TabModule(StartyFyPlugin plugin) {
        super(plugin, "tab", "TAB", "CMI");
    }

    private List<String> frames(String path) {
        List<String> out = new ArrayList<>();
        if (conf().isList(path)) {
            for (Object o : conf().getList(path)) {
                out.add(o instanceof List ? join((List<?>) o) : String.valueOf(o));
            }
        } else if (conf().getString(path) != null) {
            out.add(conf().getString(path));
        }
        return out;
    }

    private static String join(List<?> lines) {
        StringBuilder b = new StringBuilder();
        for (Object l : lines) {
            b.append(b.length() == 0 ? "" : "\n").append(l);
        }
        return b.toString();
    }

    @Override
    protected void reload(Problems problems) {
        every = Math.max(4, conf().getInt("refresh-ticks"));
        headers = frames("list.header");
        footers = frames("list.footer");
        listName = conf().getString("list.name");
        names = conf().getBoolean("names.enabled");
        namePrefix = conf().getString("names.prefix");
        nameSuffix = conf().getString("names.suffix");
        List<String> o = new ArrayList<>();
        conf().getStringList("order").forEach(g -> o.add(g.toLowerCase(Locale.ROOT)));
        order = o;
        board = conf().getBoolean("board.enabled");
        titles = frames("board.title");
        lines = conf().getStringList("board.lines");
        if (lines.size() > 15) {
            problems.add("modules/tab.yml", "board.lines: the game shows 15 lines at most");
            lines = lines.subList(0, 15);
        }
        quiet = new HashSet<>(conf().getStringList("board.not-in"));
        hideEmpty = conf().isList("board.hide-if-empty") ? conf().getStringList("board.hide-if-empty") : Collections.singletonList("title");
        List<Group> g = new ArrayList<>();
        for (Map<?, ?> one : conf().getMapList("groups")) {
            String id = one.get("name") == null ? "" : String.valueOf(one.get("name")).toLowerCase(Locale.ROOT);
            if (id.isEmpty()) {
                problems.add("modules/tab.yml", "groups: name: ? " + one);
            } else {
                g.add(new Group(id, text(one, "title", id), text(one, "prefix", ""), text(one, "suffix", "")));
            }
        }
        groups = g;
        nobody = new Group("", conf().getString("no-group.title"), conf().getString("no-group.prefix"), conf().getString("no-group.suffix"));
        List<String> texts = new ArrayList<>(headers);
        for (List<String> more : Arrays.asList(footers, titles, lines, Arrays.asList(listName, namePrefix, nameSuffix))) {
            texts.addAll(more);
        }
        String[] units = {plugin.messages().raw("tab.day", "d"), plugin.messages().raw("tab.hour", "h"), plugin.messages().raw("tab.minute", "m")};
        try {
            facts = new Facts(plugin, texts, conf().getString("number-separator"), units, conf().getString("date-format"), conf().getString("time-format"));
        } catch (IllegalArgumentException e) {
            problems.add("modules/tab.yml", "date-format, time-format: " + e.getMessage());
            facts = new Facts(plugin, texts, conf().getString("number-separator"), units, "dd.MM.yyyy", "HH:mm");
        }
    }

    private static String text(Map<?, ?> from, String key, String none) {
        return from.get(key) == null ? none : String.valueOf(from.get(key));
    }

    /** The first group of the file he has the permission of. */
    private Group group(Player p) {
        for (Group g : groups) {
            if (p.hasPermission(GROUP + g.id)) {
                return g;
            }
        }
        return nobody;
    }

    @Override
    protected void enable() {
        if (!TeamPackets.works()) {
            plugin.getLogger().warning(plugin.messages().raw("tab.no-teams", "Names above heads and the board do not work on this server version"));
        }
        listen(this);
        step = 0;
        every(2L, this::tick);
        Listener yumi = new Listener() { };
        listen(yumi);
        java.util.function.Consumer<java.util.UUID> changedLook = id -> { // any thread: his own tab, name and board at once,
            Player changed = Bukkit.getPlayer(id);                        // then the others only learn his new name above the head
            if (changed != null && on()) {
                plugin.sched().entity(changed, () -> {
                    refresh(changed);
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (o != changed) {
                            plugin.sched().entity(o, () -> teachOnly(o));
                        }
                    }
                });
            }
        };
        Runnable everyone = () -> { // a plugin was switched on after us: each player once
            if (on()) {
                for (Player o : Bukkit.getOnlinePlayers()) {
                    plugin.sched().entity(o, () -> refresh(o));
                }
            }
        };
        Yumi.listen(plugin, yumi, changedLook, everyone);
        me.tearsmilk.startyfy.hook.Clans.listen(plugin, yumi, changedLook, everyone); // {clan_...} in the tab, above heads, on the board
        me.tearsmilk.startyfy.hook.Credits.listen(plugin, yumi, changedLook, everyone); // {credits}
        me.tearsmilk.startyfy.hook.Titles.listen(plugin, yumi, changedLook, everyone); // {title}, {title_after}, {title_before}
        command("board", "sidebar").everyone().player((p, a) -> {
            boolean off = noBoard.add(p.getUniqueId());
            if (!off) {
                noBoard.remove(p.getUniqueId());
            }
            refresh(p);
            plugin.messages().send(p, off ? "tab.board-off" : "tab.board-on");
        });
    }

    @Override
    protected void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Told t = told.get(p.getUniqueId());
            if (t == null) {
                continue;
            }
            Runnable clean = () -> {
                p.setPlayerListHeaderFooter("", "");
                p.setPlayerListName(null);
                if (TeamPackets.works()) {
                    new HashSet<>(teams(t)).forEach(team -> TeamPackets.remove(p, team));
                    hideBoard(p, t);
                }
            };
            if (!plugin.isEnabled() || plugin.sched().owns(p)) {
                try {
                    clean.run();
                } catch (RuntimeException e) {
                    // the server is stopping
                }
            } else {
                plugin.sched().entity(p, clean);
            }
        }
        told.clear();
        looks.clear();
    }

    private static List<String> teams(Told t) {
        List<String> out = new ArrayList<>();
        t.looks.values().forEach(l -> out.add(l.team));
        return out;
    }

    private void tick() {
        step += 2;
        if (step % every < 2) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(p, () -> refresh(p));
            }
        }
    }

    @EventHandler
    public void onReady(PlayerReadyEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        looks.remove(id);
        told.remove(id);
        noBoard.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorld(PlayerTeleportEvent event) {
        if (event.getTo() != null && event.getFrom().getWorld() != event.getTo().getWorld()) {
            plugin.sched().entityLater(event.getPlayer(), () -> refresh(event.getPlayer()), 2L);
        }
    }

    // ---------------------------------------------------------------- the thread of the player

    private void refresh(Player p) {
        if (!on() || !p.isOnline() || !plugin.logins().passed(p)) {
            return;
        }
        Told t = told.computeIfAbsent(p.getUniqueId(), x -> new Told());
        Ranks r = Ranks.of(p);
        Group g = r.group.isEmpty() && r.prefix.isEmpty() && r.suffix.isEmpty() ? group(p) : new Group(r.group, r.title, r.prefix, r.suffix);
        List<String> all = new ArrayList<>(Arrays.asList("name", Messages.literal(p.getName()), "prefix", g.prefix, "suffix", g.suffix, "group", g.title, "ping", String.valueOf(ping(p)),
                "online", String.valueOf(Bukkit.getOnlinePlayers().size()), "most", String.valueOf(Bukkit.getMaxPlayers()), "world", p.getWorld().getName()));
        all.addAll(facts.of(p, t));
        String[] v = all.toArray(new String[0]);
        long frame = step / every;
        String head = frame(headers, frame);
        String foot = frame(footers, frame);
        String both = Messages.format(p, head, v) + "\u0000" + Messages.format(p, foot, v);
        if (!both.equals(t.head)) {
            t.head = both;
            int cut = both.indexOf('\u0000');
            p.setPlayerListHeaderFooter(both.substring(0, cut), both.substring(cut + 1));
        }
        if (listName != null && !listName.isEmpty()) {
            String n = Messages.format(p, listName, v);
            if (!n.equals(t.list)) {
                t.list = n;
                p.setPlayerListName(n);
            }
        }
        if (!TeamPackets.works()) {
            return;
        }
        String prefix = names ? Messages.format(p, namePrefix == null ? "" : namePrefix, v) : "";
        looks.put(p.getUniqueId(), new Look(p.getName(), team(p, place(r.source == Ranks.Source.YUMI ? Yumi.tabOrder() : null, order, g.id)), prefix, names ? Messages.format(p, nameSuffix == null ? "" : nameSuffix, v) : "", color(prefix)));
        teach(p, t);
        board(p, t, v, frame);
    }

    /** Only the names above heads that have changed: what one other player looks like now. On his thread. */
    private void teachOnly(Player p) {
        Told t = told.get(p.getUniqueId());
        if (on() && t != null && p.isOnline() && TeamPackets.works()) {
            teach(p, t);
        }
    }

    private static String frame(List<String> all, long n) {
        return all.isEmpty() ? "" : all.get((int) (n % all.size()));
    }

    private static int ping(Player p) {
        try {
            return (Integer) Player.class.getMethod("getPing").invoke(p);
        } catch (ReflectiveOperationException e) {
            try {
                Object h = p.getClass().getMethod("getHandle").invoke(p);
                return h.getClass().getField("ping").getInt(h);
            } catch (ReflectiveOperationException e2) {
                return 0;
            }
        }
    }

    /**
     * The place of a group in the list, from 0 at the top, 99 = after all. Groups of Yumi stand by their tab place (its
     * weight unless its groups.yml says tab:), the others in the order of the settings.
     *
     * @param yumi all groups of Yumi, or null when the group is not one of Yumi
     */
    static int place(List<String> yumi, List<String> order, String group) {
        String g = group == null ? "" : group.toLowerCase(Locale.ROOT);
        int at = yumi != null ? yumi.indexOf(g) : -1;
        if (at < 0) {
            at = order.indexOf(g);
        }
        return at < 0 ? 99 : Math.min(98, at);
    }

    /** The game sorts the list by the names of teams: first the place of the group, then the name. At most 16 characters. */
    private String team(Player p, int at) {
        String place = String.format(Locale.ROOT, "%02d", at);
        String name = p.getName().toLowerCase(Locale.ROOT);
        return "s" + place + (name.length() > 7 ? name.substring(0, 7) : name) + "_" + String.format(Locale.ROOT, "%05x", p.getUniqueId().hashCode() & 0xFFFFF);
    }

    /** The colour the prefix ends with is the colour of the name. */
    static int color(String text) {
        int out = 21;
        for (int i = 0; i + 1 < text.length(); i++) {
            if (text.charAt(i) == '\u00a7') {
                char c = Character.toLowerCase(text.charAt(i + 1));
                int n = "0123456789abcdef".indexOf(c);
                if (c == 'x' && i + 13 < text.length()) {
                    out = near(text, i);
                    i += 13;
                } else if (c == 'r') {
                    out = 21;
                } else if (n >= 0) {
                    out = n;
                }
            }
        }
        return out;
    }

    private static final int[] COLORS = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555,
            0xFF55FF, 0xFFFF55, 0xFFFFFF};

    /** A name can have one of 16 colours only. */
    private static int near(String text, int at) {
        int rgb;
        try {
            StringBuilder hex = new StringBuilder();
            for (int k = 0; k < 6; k++) {
                hex.append(text.charAt(at + 3 + k * 2));
            }
            rgb = Integer.parseInt(hex.toString(), 16);
        } catch (RuntimeException e) {
            return 21;
        }
        int best = 15;
        long least = Long.MAX_VALUE;
        for (int c = 0; c < 16; c++) {
            long r = (COLORS[c] >> 16) - (rgb >> 16);
            long g = (COLORS[c] >> 8 & 255) - (rgb >> 8 & 255);
            long b = (COLORS[c] & 255) - (rgb & 255);
            long d = r * r + g * g + b * b;
            if (d < least) {
                least = d;
                best = c;
            }
        }
        return best;
    }

    /** Tells his game what has changed about all players. */
    private void teach(Player p, Told t) {
        for (Map.Entry<UUID, Look> e : looks.entrySet()) {
            Look now = e.getValue();
            Look old = t.looks.get(e.getKey());
            if (now.same(old)) {
                continue;
            }
            boolean fresh = old == null || !old.team.equals(now.team);
            if (old != null && fresh) {
                TeamPackets.remove(p, old.team);
            }
            TeamPackets.team(p, now.team, fresh, now.prefix, now.suffix, now.color, true, true, Collections.singletonList(now.name));
            t.looks.put(e.getKey(), now);
        }
        t.looks.entrySet().removeIf(e -> {
            if (looks.containsKey(e.getKey())) {
                return false;
            }
            TeamPackets.remove(p, e.getValue().team);
            return true;
        });
    }

    // ---------------------------------------------------------------- the board

    private static String member(int line) {
        return "\u00a7" + Integer.toHexString(line) + "\u00a7r";
    }

    private void board(Player p, Told t, String[] v, long frame) {
        if (!board || lines.isEmpty() || noBoard.contains(p.getUniqueId()) || quiet.contains(p.getWorld().getName())) {
            hideBoard(p, t);
            return;
        }
        String title = Messages.format(p, frame(titles, frame), v);
        List<String> now = new ArrayList<>();
        for (String l : shown(lines, hideEmpty, v)) {
            now.add(Messages.format(p, l, v));
        }
        if (now.isEmpty()) {
            hideBoard(p, t);
            return;
        }
        if (t.title != null && t.lines.size() != now.size()) {
            hideBoard(p, t);
        }
        boolean fresh = t.title == null;
        if (fresh) {
            TeamPackets.sidebar(p, BOARD, 0, title);
        } else if (!title.equals(t.title)) {
            TeamPackets.sidebar(p, BOARD, 2, title);
        }
        for (int i = 0; i < now.size(); i++) {
            if (fresh || !now.get(i).equals(t.lines.get(i))) {
                TeamPackets.team(p, BOARD + i, fresh, now.get(i), "", 21, true, true, Arrays.asList(member(i)));
            }
            if (fresh) {
                TeamPackets.line(p, BOARD, member(i), now.size() - i);
            }
        }
        t.title = title;
        t.lines = now;
    }

    /**
     * The lines of the board without those that hold a word of board.hide-if-empty that is empty now (a player without a
     * title has no line "Титул: {title}"). A word that is not known here does not hide its line.
     *
     * @param v word, value, word, value
     */
    static List<String> shown(List<String> lines, List<String> hideEmpty, String[] v) {
        List<String> out = new ArrayList<>(lines.size());
        next:
        for (String l : lines) {
            for (String word : hideEmpty) {
                if (l.contains("{" + word + "}")) {
                    for (int i = 0; i + 1 < v.length; i += 2) {
                        if (v[i].equals(word) && blank(v[i + 1])) {
                            continue next;
                        }
                    }
                }
            }
            out.add(l);
        }
        return out;
    }

    /** Nothing but spaces and colour codes. */
    static boolean blank(String value) {
        return value.replaceAll("(?i)[\u00a7&][0-9a-fk-orx]", "").replaceAll("<[^<>]*>", "").trim().isEmpty();
    }

    private static void hideBoard(Player p, Told t) {
        if (t.title != null) {
            TeamPackets.sidebar(p, BOARD, 1, "");
            for (int i = 0; i < t.lines.size(); i++) {
                TeamPackets.remove(p, BOARD + i);
            }
            t.title = null;
            t.lines = Collections.emptyList();
        }
    }
}
