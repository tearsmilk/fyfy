package me.tearsmilk.eventyfy.tree;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A player may do something only every so many ticks. No Bukkit. */
final class Pace {

    private final int ticks;
    private final Map<UUID, Integer> last = new HashMap<>();

    Pace(int ticks) {
        this.ticks = ticks;
    }

    boolean may(UUID player, int now) {
        Integer before = last.get(player);
        if (before != null && now - before < ticks) {
            return false;
        }
        last.put(player, now);
        return true;
    }
}
