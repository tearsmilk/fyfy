package me.tearsmilk.clanfy.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Which clans have asked whom. Times are milliseconds. Main thread. No Bukkit. */
public final class Invites {

    /** Asked -> clan -> until when. */
    private final Map<UUID, Map<Long, Long>> open = new HashMap<>();

    /** @return false when this clan has asked him already and he has not answered */
    public boolean ask(UUID who, long clan, long now, long timeout) {
        if (of(who, now).contains(clan)) {
            return false;
        }
        open.computeIfAbsent(who, k -> new LinkedHashMap<>()).put(clan, now + timeout);
        return true;
    }

    /** Clans whose question still counts, the newest last. */
    public List<Long> of(UUID who, long now) {
        Map<Long, Long> all = open.getOrDefault(who, new HashMap<>());
        all.values().removeIf(until -> until <= now);
        return new ArrayList<>(all.keySet());
    }

    /** It is answered. @return false when there is none (any more) */
    public boolean take(UUID who, long clan, long now) {
        return of(who, now).contains(clan) && open.get(who).remove(clan) != null;
    }

    public void forget(UUID who) {
        open.remove(who);
    }
}
