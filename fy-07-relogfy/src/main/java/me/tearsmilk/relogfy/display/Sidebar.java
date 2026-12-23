package me.tearsmilk.relogfy.display;

import me.tearsmilk.relogfy.RelogFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The combat sidebar. The player gets a scoreboard of his own for the time of the
 * fight; teams (name colours, prefixes, collision) and the numbers under names and
 * in the tab list are mirrored from the one he had, which is put back afterwards.
 */
public final class Sidebar {

    private static final String PREFIX = "rlgfy_";
    private static final int MAX_LINES = 15;

    private static final class View {
        Scoreboard own;
        Scoreboard before;
        Objective objective;
        final List<Team> lines = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        String title = "";
    }

    private final RelogFyPlugin plugin;
    private final Map<UUID, View> views = new ConcurrentHashMap<>();
    private final boolean supported;

    public Sidebar(RelogFyPlugin plugin) {
        this.plugin = plugin;
        boolean works;
        try {
            works = Bukkit.getScoreboardManager() != null && Bukkit.getScoreboardManager().getNewScoreboard() != null;
        } catch (RuntimeException e) {
            works = false; // Folia
        }
        this.supported = works;
    }

    public boolean supported() {
        return supported;
    }

    public void show(Player player, String[] values) {
        if (!supported) {
            return;
        }
        View view = views.computeIfAbsent(player.getUniqueId(), id -> create());
        Scoreboard current = player.getScoreboard();
        if (!current.equals(view.own)) {
            // the first time, or another plugin has just given the player a new board
            view.before = current;
            mirror(view);
            player.setScoreboard(view.own);
        } else {
            mirror(view);
        }
        draw(player, view, values);
    }

    public void hide(Player player) {
        View view = views.remove(player.getUniqueId());
        if (view != null && view.before != null && player.getScoreboard().equals(view.own)) {
            player.setScoreboard(view.before);
        }
    }

    private View create() {
        View view = new View();
        view.own = Bukkit.getScoreboardManager().getNewScoreboard();
        view.objective = view.own.registerNewObjective(PREFIX + "side", "dummy", " ");
        view.objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        blankNumbers(view.objective);
        return view;
    }

    private void draw(Player player, View view, String[] values) {
        String title = cut(plugin.messages().get(player, "display.sidebar.title", values), 128);
        if (!title.equals(view.title)) {
            view.objective.setDisplayName(title);
            view.title = title;
        }
        List<String> lines = plugin.messages().rawList("display.sidebar.lines");
        int count = Math.min(MAX_LINES, lines.size());
        for (int i = 0; i < count; i++) {
            String text = cut(me.tearsmilk.relogfy.util.Messages.format(player, lines.get(i), values), 64);
            if (i >= view.lines.size()) {
                Team team = view.own.registerNewTeam(PREFIX + i);
                String entry = ChatColor.values()[i].toString() + ChatColor.RESET;
                team.addEntry(entry);
                view.objective.getScore(entry).setScore(count - i);
                view.lines.add(team);
                view.texts.add("");
            }
            if (!text.equals(view.texts.get(i))) {
                view.lines.get(i).setPrefix(text);
                view.texts.set(i, text);
            }
        }
        while (view.lines.size() > count) { // fewer lines after a reload
            int last = view.lines.size() - 1;
            for (String entry : view.lines.get(last).getEntries()) {
                view.own.resetScores(entry);
            }
            view.lines.remove(last).unregister();
            view.texts.remove(last);
        }
    }

    /** Cut to a number of visible characters: 1.16 refuses longer texts. */
    static String cut(String text, int max) {
        int visible = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ChatColor.COLOR_CHAR) {
                i++;
            } else if (++visible > max) {
                return text.substring(0, i);
            }
        }
        return text;
    }

    // ------------------------------------------------------------------ mirror

    private void mirror(View view) {
        Scoreboard from = view.before;
        if (from == null) {
            return;
        }
        try {
            Set<String> names = new HashSet<>();
            for (Team t : from.getTeams()) {
                if (!t.getName().startsWith(PREFIX)) {
                    names.add(t.getName());
                    copy(t, view.own);
                }
            }
            for (Team t : view.own.getTeams()) {
                if (!t.getName().startsWith(PREFIX) && !names.contains(t.getName())) {
                    t.unregister();
                }
            }
            scores(from, view.own, DisplaySlot.BELOW_NAME);
            scores(from, view.own, DisplaySlot.PLAYER_LIST);
        } catch (IllegalStateException e) {
            // the other plugin removed a team or an objective meanwhile: the next pass gets it right
        }
    }

    private static void copy(Team from, Scoreboard board) {
        Team to = board.getTeam(from.getName());
        if (to == null) {
            to = board.registerNewTeam(from.getName());
        }
        if (!text(from, to, "prefix") && !from.getPrefix().equals(to.getPrefix())) {
            to.setPrefix(from.getPrefix());
        }
        if (!text(from, to, "suffix") && !from.getSuffix().equals(to.getSuffix())) {
            to.setSuffix(from.getSuffix());
        }
        if (from.getColor() != to.getColor()) {
            to.setColor(from.getColor());
        }
        if (from.allowFriendlyFire() != to.allowFriendlyFire()) {
            to.setAllowFriendlyFire(from.allowFriendlyFire());
        }
        if (from.canSeeFriendlyInvisibles() != to.canSeeFriendlyInvisibles()) {
            to.setCanSeeFriendlyInvisibles(from.canSeeFriendlyInvisibles());
        }
        for (Team.Option option : Team.Option.values()) {
            if (from.getOption(option) != to.getOption(option)) {
                to.setOption(option, from.getOption(option));
            }
        }
        Set<String> wanted = from.getEntries();
        Set<String> has = to.getEntries();
        for (String e : wanted) {
            if (!has.contains(e)) {
                to.addEntry(e);
            }
        }
        for (String e : has) {
            if (!wanted.contains(e)) {
                to.removeEntry(e);
            }
        }
    }

    /** Paper keeps components: a legacy string would lose the fonts of glyphs. */
    private static boolean text(Team from, Team to, String name) {
        try {
            Class<?> component = Class.forName("net.kyori.adventure.text.Component");
            Method get = Team.class.getMethod(name);
            Object value = get.invoke(from);
            if (!value.equals(get.invoke(to))) {
                Team.class.getMethod(name, component).invoke(to, value);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static void scores(Scoreboard from, Scoreboard to, DisplaySlot slot) {
        Objective source = from.getObjective(slot);
        Objective copy = to.getObjective(slot);
        if (source == null) {
            if (copy != null) {
                copy.unregister();
            }
            return;
        }
        String name = PREFIX + (slot == DisplaySlot.BELOW_NAME ? "below" : "list");
        if (copy == null) {
            copy = to.registerNewObjective(name, "dummy", source.getDisplayName(), source.getRenderType());
            copy.setDisplaySlot(slot);
        } else if (!copy.getDisplayName().equals(source.getDisplayName())) {
            copy.setDisplayName(source.getDisplayName());
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            Score score = source.getScore(p.getName());
            Score own = copy.getScore(p.getName());
            if (score.isScoreSet() && (!own.isScoreSet() || own.getScore() != score.getScore())) {
                own.setScore(score.getScore());
            }
        }
    }

    /** Hides the red numbers at the right; Paper 1.20.4+ only. */
    private static void blankNumbers(Objective objective) {
        try {
            Class<?> format = Class.forName("io.papermc.paper.scoreboard.numbers.NumberFormat");
            Object blank = format.getMethod("blank").invoke(null);
            Objective.class.getMethod("numberFormat", format).invoke(objective, blank);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not on this server
        }
    }
}
