package me.tearsmilk.systematic.trade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who has asked whom. The time is given in milliseconds. No Bukkit. */
public final class Requests {

    /** Asked -> who asks -> until when. */
    private final Map<UUID, Map<UUID, Long>> open = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    /** Milliseconds he has to wait before he asks again, 0 = he may. */
    public long wait(UUID from, long now, long cooldown) {
        return Math.max(0, last.getOrDefault(from, now - cooldown) + cooldown - now);
    }

    public void ask(UUID from, UUID to, long now, long timeout) {
        last.put(from, now);
        Map<UUID, Long> all = open.computeIfAbsent(to, k -> new LinkedHashMap<>());
        all.remove(from); // the newest last
        all.put(from, now + timeout);
    }

    /** Those that still count, the newest last. */
    public List<UUID> of(UUID asked, long now) {
        Map<UUID, Long> all = open.getOrDefault(asked, new HashMap<>());
        all.values().removeIf(until -> until <= now);
        return new ArrayList<>(all.keySet());
    }

    /** It is answered. @return false when there is none (any more) */
    public boolean take(UUID asked, UUID from, long now) {
        return of(asked, now).contains(from) && open.get(asked).remove(from) != null;
    }

    /** He has left. */
    public void forget(UUID who) {
        open.remove(who);
        last.remove(who);
        open.values().forEach(all -> all.remove(who));
    }
}
