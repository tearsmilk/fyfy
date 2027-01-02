package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The active title of a player from the plugin Systematic, by reflection: nothing of it is needed to build or run StartyFy.
 * Without Systematic or without a title every word is "".
 */
public final class Titles {

    /** Kept apart so that a copy of the code does not change it. */
    static final String EVENT = "me.tearsmilk.systematic" + ".api.TitleChangeEvent";
    /** {title}, {title_after} (" " + title), {title_before} (title + " "): all "" without a title. */
    public static final List<String> WORDS = Arrays.asList("title", "title_after", "title_before");

    private static volatile Object plugin;
    private static volatile Method value;

    private Titles() {}

    /** The title with its colours (§), "" without Systematic or without a title. Any thread. */
    public static String value(UUID id) {
        Plugin p = Bukkit.getPluginManager().getPlugin(Credits.NAME);
        if (id == null || p == null || !p.isEnabled()) {
            return "";
        }
        try {
            Method m = value;
            if (m == null || plugin != p) { // loaded again by a plugin manager
                m = Class.forName(Credits.API, true, p.getClass().getClassLoader()).getMethod("value", UUID.class, String.class);
                value = m;
                plugin = p;
            }
            Object v = m.invoke(null, id, "title");
            return v == null ? "" : v.toString().trim();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return ""; // a Systematic without titles
        }
    }

    /** One of {@link #WORDS} for this title; null for another word. */
    public static String word(String word, String title) {
        String t = title == null ? "" : title;
        switch (word) {
            case "title":
                return t;
            case "title_after":
                return t.isEmpty() ? "" : " " + t;
            case "title_before":
                return t.isEmpty() ? "" : t + " ";
            default:
                return null;
        }
    }

    /** title, value, title_after, value, title_before, value. */
    public static String[] values(UUID id) {
        String t = value(id);
        String[] out = new String[WORDS.size() * 2];
        for (int i = 0; i < WORDS.size(); i++) {
            out[2 * i] = WORDS.get(i);
            out[2 * i + 1] = word(WORDS.get(i), t);
        }
        return out;
    }

    /** Calls back with the player whose title has changed; once for everybody when Systematic is switched on later. */
    public static void listen(Plugin owner, org.bukkit.event.Listener listener, Consumer<UUID> changed, Runnable everyone) {
        Follow.listen(owner, listener, Credits.NAME, EVENT, null, changed, everyone);
    }
}
