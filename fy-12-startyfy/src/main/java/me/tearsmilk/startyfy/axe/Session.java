package me.tearsmilk.startyfy.axe;

import org.bukkit.Material;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** What the axe remembers about a player until he has been away for a while. Actions run one after another. */
final class Session {

    static final int WAITING = 10;

    /** An action. It has to call done exactly once. */
    interface Task {
        void start(Runnable done);
    }

    final UUID id;
    volatile Clip clip;
    volatile Mask mask = Mask.ALL;
    volatile String maskText = "";
    final Map<Material, Brush> brushes = new ConcurrentHashMap<>();
    volatile Edit running;
    volatile long left; // when he quit, 0 = online
    private final Deque<Task> queue = new ArrayDeque<>();
    private boolean busy;

    Session(UUID id) {
        this.id = id;
    }

    /** The same tools for another UUID; what runs stays here. */
    Session of(UUID other) {
        Session s = new Session(other);
        s.clip = clip;
        s.mask = mask;
        s.maskText = maskText;
        s.brushes.putAll(brushes);
        s.left = left;
        return s;
    }

    /** @return false when too much is waiting already */
    boolean add(Task task) {
        synchronized (this) {
            if (busy) {
                if (queue.size() >= WAITING) {
                    return false;
                }
                queue.add(task);
                return true;
            }
            busy = true;
        }
        task.start(this::next);
        return true;
    }

    private void next() {
        Task task;
        synchronized (this) {
            running = null;
            task = queue.poll();
            if (task == null) {
                busy = false;
                return;
            }
        }
        task.start(this::next);
    }

    synchronized boolean busy() {
        return busy;
    }

    /** Forget what waits and stop what runs. */
    synchronized boolean cancel() {
        boolean had = busy;
        queue.clear();
        Edit e = running;
        if (e != null) {
            e.stop = true;
        }
        return had;
    }
}
