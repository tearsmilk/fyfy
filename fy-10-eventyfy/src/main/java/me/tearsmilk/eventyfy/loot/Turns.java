package me.tearsmilk.eventyfy.loot;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * Money of one player moves one step at a time, otherwise his balance could not tell after a crash which step was made.
 * Whoever got a turn has to call {@link #done} with the same id.
 */
final class Turns {

    private final Map<UUID, Deque<Runnable>> waiting = new HashMap<>();
    private final Executor global;
    private final BooleanSupplier running;

    /** @param running false once the plugin stops: nothing new begins then */
    Turns(Executor global, BooleanSupplier running) {
        this.global = global;
        this.running = running;
    }

    /** Run on the global thread once every earlier step of this player is done. */
    void take(UUID player, Runnable step) {
        if (free(player, step)) {
            global.execute(step);
        }
    }

    /** One step for two players. At once and on this thread when nothing is in the way, so that it may be waited for. */
    void both(UUID a, UUID b, Runnable step) {
        boolean order = a.compareTo(b) < 0; // always the same one first, or two such steps could wait for each other
        UUID second = order ? b : a;
        now(order ? a : b, () -> now(second, step));
    }

    private void now(UUID player, Runnable step) {
        if (free(player, step)) {
            step.run();
        }
    }

    private synchronized boolean free(UUID player, Runnable step) {
        Deque<Runnable> queue = waiting.get(player);
        if (queue != null) {
            queue.add(step);
            return false;
        }
        waiting.put(player, new ArrayDeque<>());
        return true;
    }

    void done(UUID player) {
        Runnable next;
        synchronized (this) {
            Deque<Runnable> queue = waiting.get(player);
            next = queue == null || !running.getAsBoolean() ? null : queue.poll();
            if (next == null) {
                waiting.remove(player);
                return;
            }
        }
        global.execute(next);
    }
}
