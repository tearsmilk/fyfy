package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * The groups plugin Yumi, by reflection: nothing of it is needed to build or run StartyFy. Every method of its API
 * answers at once on any thread, so this does too.
 */
public final class Yumi {

    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.yumi" + ".api.YumiApi";
    static final String EVENT = "me.tearsmilk.yumi" + ".api.GroupChangeEvent";
    static final String DEFAULT = "default";

    static final class Api {
        final Object plugin;
        final Method ready;
        final Method group;
        final Method display;
        final Method prefix;
        final Method suffix;
        final Method weight;
        final Method all;
        /** null on a Yumi older than groups(UUID). */
        final Method owned;
        /** Null with a Yumi older than the tab places: then the weight is the place. */
        final Method tab;

        Api(Object plugin, ClassLoader loader) throws ReflectiveOperationException {
            this.plugin = plugin;
            Class<?> c = Class.forName(API, true, loader);
            ready = c.getMethod("isReady");
            group = c.getMethod("primaryGroup", UUID.class);
            display = c.getMethod("display", String.class);
            prefix = c.getMethod("prefix", UUID.class);
            suffix = c.getMethod("suffix", UUID.class);
            weight = c.getMethod("weight", String.class);
            all = c.getMethod("allGroups");
            Method o = null;
            try {
                o = c.getMethod("groups", UUID.class);
            } catch (NoSuchMethodException e) {
                // an old Yumi: only the main group is known
            }
            owned = o;
            Method t;
            try {
                t = c.getMethod("tab", String.class);
            } catch (NoSuchMethodException e) {
                t = null;
            }
            tab = t;
        }
    }

    private static volatile Api api;

    private Yumi() {}

    /** Null while Yumi is not here or not on. */
    private static Api api() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Yumi");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Api a = api;
        if (a == null || a.plugin != p) { // loaded again by a plugin manager
            try {
                a = new Api(p, p.getClass().getClassLoader());
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
            api = a;
        }
        return ready(a) ? a : null;
    }

    static boolean ready(Api a) {
        try {
            return (Boolean) a.ready.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public static boolean here() {
        return api() != null;
    }

    /** What Yumi knows of him; null when Yumi is not here, or he is in "default" and it gives him nothing to show. */
    static Ranks of(UUID id) {
        return read(api(), id);
    }

    static Ranks read(Api a, UUID id) {
        if (a == null) {
            return null;
        }
        try {
            String group = (String) a.group.invoke(null, id);
            String prefix = (String) a.prefix.invoke(null, id);
            String suffix = (String) a.suffix.invoke(null, id);
            if ((group == null || group.equals(DEFAULT)) && empty(prefix) && empty(suffix)) {
                return null;
            }
            String g = group == null ? DEFAULT : group;
            return new Ranks(g, (String) a.display.invoke(null, g), prefix, suffix, (Integer) a.weight.invoke(null, g), Ranks.Source.YUMI);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static boolean empty(String s) {
        return s == null || s.isEmpty();
    }

    /** The id of his main group ("default" too); null while Yumi is not here. */
    public static String group(UUID id) {
        Api a = api();
        if (a == null || id == null) {
            return null;
        }
        try {
            String g = (String) a.group.invoke(null, id);
            return g == null ? DEFAULT : g;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Whether he has this group at all, timed or for ever, whatever group is shown for him. False while Yumi is not here. */
    public static boolean has(UUID id, String group) {
        return has(api(), id, group, System.currentTimeMillis());
    }

    static boolean has(Api a, UUID id, String group, long now) {
        if (a == null || id == null || group == null) {
            return false;
        }
        try {
            if (a.owned == null) {
                return group.equalsIgnoreCase((String) a.group.invoke(null, id));
            }
            @SuppressWarnings("unchecked")
            java.util.Map<String, Long> all = (java.util.Map<String, Long>) a.owned.invoke(null, id);
            if (all == null) {
                return false;
            }
            for (java.util.Map.Entry<String, Long> e : all.entrySet()) {
                if (e.getKey().equalsIgnoreCase(group) && (e.getValue() == null || e.getValue() == 0 || e.getValue() > now)) {
                    return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Whether a player in group "has" stands at least as high as "wanted" in the list of all groups (the highest first).
     * A group that is not in the list is as high as nothing but itself.
     */
    public static boolean atLeast(List<String> all, String has, String wanted) {
        if (has == null || wanted == null) {
            return false;
        }
        if (has.equalsIgnoreCase(wanted)) {
            return true;
        }
        int mine = -1;
        int need = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).equalsIgnoreCase(has)) {
                mine = i;
            }
            if (all.get(i).equalsIgnoreCase(wanted)) {
                need = i;
            }
        }
        return mine >= 0 && need >= 0 && mine <= need;
    }

    /** Ids of all groups, the highest first; empty while Yumi is not here. */
    public static List<String> groups() {
        return groups(api());
    }

    static List<String> groups(Api a) {
        if (a == null) {
            return Collections.emptyList();
        }
        try {
            @SuppressWarnings("unchecked")
            List<String> all = (List<String>) a.all.invoke(null);
            return all == null ? Collections.<String>emptyList() : all;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    /**
     * Ids of all groups in the order of the tab list, the highest first; empty while Yumi is not here. A group may stand in
     * the tab elsewhere than its weight says (tab: in its groups.yml): its prefix wins over the others, its place does not.
     */
    public static List<String> tabOrder() {
        Api a = api();
        List<String> all = groups(a);
        if (a == null || a.tab == null || all.isEmpty()) {
            return all;
        }
        return byTab(all, g -> {
            try {
                return (Integer) a.tab.invoke(null, g);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return Integer.MIN_VALUE; // keeps its place among those that cannot be asked either
            }
        });
    }

    /** @param all the highest first, by weight: equal tab places keep that order; "default" stays at the end */
    static List<String> byTab(List<String> all, ToIntFunction<String> tab) {
        Map<String, Integer> places = new HashMap<>();
        for (String g : all) {
            places.put(g, g.equals(DEFAULT) ? Integer.MIN_VALUE : tab.applyAsInt(g));
        }
        List<String> out = new ArrayList<>(all);
        out.sort((x, y) -> Integer.compare(places.get(y), places.get(x))); // a stable sort
        return out;
    }

    /**
     * Calls back with the UUID of the player whenever his groups change, on whatever thread Yumi says it; once for everybody
     * when Yumi is switched on later. Undo with {@link HandlerList#unregisterAll(Listener)} on the given listener.
     */
    public static void listen(Plugin owner, Listener listener, Consumer<UUID> changed, Runnable everyone) {
        Follow.listen(owner, listener, "Yumi", EVENT, "group changes", changed, everyone);
    }
}
