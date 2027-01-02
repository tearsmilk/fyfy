package me.tearsmilk.yumi.core;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Who may change what. The console and holders of "*" or "yumi.admin.full" may do everything. Everybody else can hand
 * on only what he has himself, cannot touch "*" and the permissions of this plugin, and nobody above him. It compares
 * what a change makes of a player or a group with what was before, so there is no way around it by another command.
 */
public final class Guard {

    /** Who wants to change something. */
    public interface Actor {
        /** The console, or somebody with "*" or yumi.admin.full. */
        boolean full();

        /** An operator of the server: above everybody who is not full. */
        boolean operator();

        boolean has(String node);

        /** What he does not have below "plugin.*", as far as somebody knows its name. */
        Set<String> deniedBelow(String star);

        int weight();
    }

    private Guard() {}

    /** "*" and everything of this plugin. */
    public static boolean guarded(String node) {
        return node.equals("*") || node.equals("yumi") || node.startsWith("yumi.");
    }

    /** @return the node he may not hand on, or null when the change is allowed */
    public static String refused(Actor who, Rights before, Rights after) {
        if (who.full()) {
            return null;
        }
        String guarded = changed(before, after); // the most important reason first
        if (guarded != null) {
            return guarded;
        }
        Set<String> all = new LinkedHashSet<>(before.named().keySet());
        all.addAll(after.named().keySet());
        for (String node : all) {
            Boolean was = before.check(node);
            Boolean is = after.check(node);
            if (was == null ? is == null : was.equals(is)) {
                continue;
            }
            boolean gained = Boolean.TRUE.equals(is) || Boolean.FALSE.equals(was); // what is no longer forbidden may be allowed by itself
            if (gained && !who.has(node)) {
                return node;
            }
            if (gained && node.endsWith("*")) {
                for (String below : who.deniedBelow(node)) {
                    if (Boolean.TRUE.equals(after.check(below)) && !Boolean.TRUE.equals(before.check(below))) {
                        return below;
                    }
                }
            }
        }
        return null;
    }

    /** The first of "*" and the permissions of this plugin that is different afterwards, null = none. */
    public static String changed(Rights before, Rights after) {
        Set<String> all = new LinkedHashSet<>();
        all.add("*");
        all.add("yumi.admin.full");
        all.addAll(before.named().keySet());
        all.addAll(after.named().keySet());
        for (String node : all) {
            Boolean was = before.check(node);
            Boolean is = after.check(node);
            if (guarded(node) && (was == null ? is != null : !was.equals(is))) {
                return node;
            }
        }
        return null;
    }

    /** Whether he may give, take and change a group of this weight. */
    public static boolean above(Actor who, int weight) {
        return who.full() || who.operator() || weight <= who.weight();
    }

    /** Whether he may change anything of this player. */
    public static boolean above(Actor who, Rights target, boolean himself) {
        if (who.full() || himself) {
            return true;
        }
        if (Boolean.TRUE.equals(target.check("*")) || Boolean.TRUE.equals(target.check("yumi.admin.full"))) {
            return false;
        }
        return above(who, target.primary.weight);
    }

    /** The same for a change of the groups themselves: what each of them would make of a player. */
    public static String refused(Actor who, Groups before, Groups after) {
        if (who.full()) {
            return null;
        }
        Set<String> ids = new LinkedHashSet<>();
        before.all().forEach(g -> ids.add(g.id));
        after.all().forEach(g -> ids.add(g.id));
        for (String id : ids) {
            String node = refused(who, member(before, id), member(after, id));
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    /**
     * What is taken from a group reaches those above that inherit it.
     *
     * @return a group above him that would lose something, null = none
     */
    public static String hurt(Actor who, Groups before, Groups after) {
        for (Group g : before.all()) {
            if (above(who, g.weight) || after.get(g.id) == null) {
                continue;
            }
            Rights old = member(before, g.id);
            Rights now = member(after, g.id);
            Set<String> all = new LinkedHashSet<>(old.named().keySet());
            all.addAll(now.named().keySet());
            for (String node : all) {
                Boolean was = old.check(node);
                Boolean is = now.check(node);
                if (Boolean.TRUE.equals(was) && !Boolean.TRUE.equals(is) || was == null && Boolean.FALSE.equals(is)) {
                    return g.id;
                }
            }
        }
        return null;
    }

    /** See {@link #changed(Rights, Rights)}, of any group. */
    public static String changed(Groups before, Groups after) {
        Set<String> ids = new LinkedHashSet<>();
        before.all().forEach(g -> ids.add(g.id));
        after.all().forEach(g -> ids.add(g.id));
        for (String id : ids) {
            String node = changed(member(before, id), member(after, id));
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    private static Rights member(Groups groups, String id) {
        return Rights.of(Person.NOBODY.with(id, 0), groups, 0, n -> (Map<String, Boolean>) null);
    }
}
