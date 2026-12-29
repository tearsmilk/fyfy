package me.tearsmilk.clanfy.api;

import java.util.List;
import java.util.UUID;

/**
 * The clans for other plugins. Every method may be called from any thread, answers at once and works for players who are
 * away. Without a clan texts are "" and numbers 0; the same while the plugin is off.
 */
public final class ClanFyApi {

    /** The answers; set by the plugin itself. */
    public interface Source {
        /** @return null when there is no such word, "" without a clan */
        String value(UUID player, String word);

        UUID leader(UUID player);

        List<UUID> members(UUID player);

        boolean together(UUID a, UUID b);
    }

    private static volatile Source source;

    private ClanFyApi() {}

    public static void source(Source next) {
        source = next;
    }

    public static boolean isReady() {
        return source != null;
    }

    /**
     * The same as %clanfy_WORD%: name, tag (with colours as section signs and a space at its end), level, points,
     * treasury, treasury_raw, role (as in the texts), role_id (leader, deputy or member), members, slots, online.
     *
     * @return null when there is no such word
     */
    public static String value(UUID player, String word) {
        Source s = source;
        return s == null ? "" : s.value(player, word);
    }

    /** The name of his clan, without colours. */
    public static String name(UUID player) {
        return value(player, "name");
    }

    /** What stands in front of his name, with section signs and the space at its end; "" = nothing. */
    public static String tag(UUID player) {
        return value(player, "tag");
    }

    public static int level(UUID player) {
        return (int) number(player, "level");
    }

    public static long points(UUID player) {
        return number(player, "points");
    }

    /** Whole coins. */
    public static long treasury(UUID player) {
        return number(player, "treasury_raw");
    }

    /** "leader", "deputy", "member", or "" without a clan. */
    public static String role(UUID player) {
        return value(player, "role_id");
    }

    private static long number(UUID player, String word) {
        String v = value(player, word);
        return v == null || v.isEmpty() ? 0 : Long.parseLong(v);
    }

    /** Null without a clan. */
    public static UUID leader(UUID player) {
        Source s = source;
        return s == null ? null : s.leader(player);
    }

    /** Everybody of his clan, he too, the leader first. A copy. */
    public static List<UUID> members(UUID player) {
        Source s = source;
        return s == null ? List.of() : s.members(player);
    }

    /** Whether both are in the same clan. */
    public static boolean together(UUID a, UUID b) {
        Source s = source;
        return s != null && s.together(a, b);
    }
}
