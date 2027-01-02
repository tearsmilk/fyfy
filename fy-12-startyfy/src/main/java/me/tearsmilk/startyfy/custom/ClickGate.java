package me.tearsmilk.startyfy.custom;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** At most one click per player in so many milliseconds: a macro or a lagging client cannot fire a button ten times. No Bukkit. */
final class ClickGate {

    private final long gap;
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();

    /** @param millis 0 = every click passes */
    ClickGate(long millis) {
        this.gap = Math.max(0, millis) * 1_000_000L;
    }

    /** Whether this click counts. A click that does not count does not move the time of the last one. @param now System.nanoTime() */
    boolean pass(UUID player, long now) {
        if (gap == 0) {
            return true;
        }
        boolean[] ok = {false};
        last.compute(player, (k, before) -> {
            if (before != null && now - before < gap) {
                return before;
            }
            ok[0] = true;
            return now;
        });
        return ok[0];
    }

    void forget(UUID player) {
        last.remove(player);
    }
}
