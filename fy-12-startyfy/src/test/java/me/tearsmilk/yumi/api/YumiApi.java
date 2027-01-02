package me.tearsmilk.yumi.api;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** For tests only: the public static methods of the real API of the groups plugin, with answers set by the test. */
public final class YumiApi {

    public static volatile boolean ready = true;
    public static final Map<UUID, String> GROUP = new HashMap<>();
    public static final Map<UUID, String> PREFIX = new HashMap<>();
    public static final Map<UUID, Map<String, Long>> OWNED = new HashMap<>();

    private YumiApi() {}

    public static boolean isReady() {
        return ready;
    }

    public static String primaryGroup(UUID player) {
        return GROUP.getOrDefault(player, "default");
    }

    public static int weight(UUID player) {
        return weight(primaryGroup(player));
    }

    public static int weight(String group) {
        return Math.max(0, 7 - allGroups().indexOf(group)) * 10;
    }

    public static Map<String, Long> groups(UUID player) {
        return OWNED.getOrDefault(player, new HashMap<>());
    }

    public static List<String> allGroups() {
        return Arrays.asList("hype", "succub", "demon", "wizard", "crystal", "holly", "aura", "default");
    }

    public static String display(String group) {
        return "\u00a7d" + group.toUpperCase();
    }

    public static String prefix(UUID player) {
        return PREFIX.getOrDefault(player, "");
    }

    public static String suffix(UUID player) {
        return "";
    }
}
