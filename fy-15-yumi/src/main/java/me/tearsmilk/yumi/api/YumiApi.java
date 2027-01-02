package me.tearsmilk.yumi.api;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Groups and permissions for other plugins. Every method may be called from any thread, answers at once and works for
 * players who are away. Groups are named by their id in small letters ("hype"). While the plugin is off everybody is in
 * "default" and nothing can be changed.
 */
public final class YumiApi {

    /** The answers; set by the plugin itself. */
    public interface Source {
        String primaryGroup(UUID player);

        Map<String, Long> groups(UUID player);

        List<String> allGroups();

        int weight(String group);

        /** Where the group stands in the tab list; a source of an older jar has the weight there. */
        default int tab(String group) {
            return weight(group);
        }

        String display(String group);

        String prefix(UUID player);

        String suffix(UUID player);

        Boolean permission(UUID player, String node);

        boolean give(UUID player, String name, String group, long seconds, String by);

        boolean take(UUID player, String group, String by);

        boolean set(UUID player, String name, String group, long seconds, String by);
    }

    /** Everybody is in it, it has no prefix. */
    public static final String DEFAULT = "default";

    private static volatile Source source;

    private YumiApi() {}

    public static void source(Source next) {
        source = next;
    }

    /** Whether the plugin is on. */
    public static boolean isReady() {
        return source != null;
    }

    /** The one with the most weight of all his groups, "default" when he has none. */
    public static String primaryGroup(UUID player) {
        Source s = source;
        return s == null ? DEFAULT : s.primaryGroup(player);
    }

    /** The weight of {@link #primaryGroup}: the more, the higher. 0 = default. */
    public static int weight(UUID player) {
        return weight(primaryGroup(player));
    }

    /**
     * Where he stands in the tab list: the tab place of {@link #primaryGroup}, the more, the higher. Most groups stand by
     * their weight; a group may have a place of its own (tab: in groups.yml), so its prefix wins and it still sorts lower.
     */
    public static int tab(UUID player) {
        Source s = source;
        return s == null ? 0 : s.tab(s.primaryGroup(player));
    }

    /** The tab place of a group; 0 when there is no such group. */
    public static int tab(String group) {
        Source s = source;
        return s == null ? 0 : s.tab(group);
    }

    /** 0 when there is no such group. */
    public static int weight(String group) {
        Source s = source;
        return s == null ? 0 : s.weight(group);
    }

    /** The groups he was given, the highest first, with their end in milliseconds since 1970; 0 = forever. Without "default". A copy. */
    public static Map<String, Long> groups(UUID player) {
        Source s = source;
        return s == null ? Collections.emptyMap() : s.groups(player);
    }

    /** Ids of all groups, the highest first, "default" at the end. */
    public static List<String> allGroups() {
        Source s = source;
        return s == null ? Collections.singletonList(DEFAULT) : s.allGroups();
    }

    /** The name of a group for people, with colours as section signs (hex as section sign x and six more). */
    public static String display(String group) {
        Source s = source;
        return s == null ? group : s.display(group);
    }

    /** What stands in front of his name, with section signs and the space at its end; "" = nothing. */
    public static String prefix(UUID player) {
        Source s = source;
        return s == null ? "" : s.prefix(player);
    }

    public static String suffix(UUID player) {
        Source s = source;
        return s == null ? "" : s.suffix(player);
    }

    /** What his groups and his own permissions say about a node; null = nothing, then the default of the plugin it belongs to counts. */
    public static Boolean permission(UUID player, String node) {
        Source s = source;
        return s == null ? null : s.permission(player, node);
    }

    /**
     * As /yumi group give. A time is added to what is left when he has the group for a time already.
     *
     * @param name    his name, may be null when he has played here
     * @param seconds 0 = forever
     * @param by      who does it, for the journal
     * @return false when there is no such group or it could not be written down; then nothing has changed
     */
    public static boolean give(UUID player, String name, String group, long seconds, String by) {
        Source s = source;
        return s != null && s.give(player, name, group, seconds, by);
    }

    /** @return false when he has not been given this group */
    public static boolean take(UUID player, String group, String by) {
        Source s = source;
        return s != null && s.take(player, group, by);
    }

    /** All his groups are replaced by this one. */
    public static boolean set(UUID player, String name, String group, long seconds, String by) {
        Source s = source;
        return s != null && s.set(player, name, group, seconds, by);
    }
}
