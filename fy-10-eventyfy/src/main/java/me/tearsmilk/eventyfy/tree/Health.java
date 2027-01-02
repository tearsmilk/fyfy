package me.tearsmilk.eventyfy.tree;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** How much a present still holds out: the hits of all players together. No Bukkit. */
final class Health {

    static final class Fighter {
        final String name;
        int hits;
        private int last;

        Fighter(String name) {
            this.name = name;
        }
    }

    final int full;
    /** Without a hit for so many ticks it is whole again, 0 = never. */
    private final int heal;
    private int left;
    private int last;
    private final Map<UUID, Fighter> fighters = new LinkedHashMap<>();

    Health(int full, int heal) {
        this.full = Math.max(1, full);
        this.heal = heal;
        this.left = this.full;
    }

    /** One hit that counts. @return whether it was the last one: true only once */
    boolean hit(UUID player, String name, int now) {
        if (left <= 0) {
            return false;
        }
        left--;
        last = now;
        Fighter f = fighters.computeIfAbsent(player, k -> new Fighter(name));
        f.hits++;
        f.last = now;
        return left == 0;
    }

    /** @return whether it has just become whole again */
    boolean heal(int now) {
        if (heal <= 0 || left <= 0 || left == full || now - last < heal) {
            return false;
        }
        left = full;
        fighters.clear();
        return true;
    }

    int left() {
        return left;
    }

    /** 0 = whole, 1 = broken. */
    double damage() {
        return (full - left) / (double) full;
    }

    /** 4 = more than three quarters are left, 1 = a quarter or less. */
    int quarter() {
        return (left * 4 + full - 1) / full;
    }

    /** Who hit the most; of equals the one who got there first. Null when nobody did. */
    Fighter best() {
        Fighter best = null;
        for (Fighter f : fighters.values()) {
            if (best == null || f.hits > best.hits || f.hits == best.hits && f.last < best.last) {
                best = f;
            }
        }
        return best;
    }

    /** Whether he hit it not longer ago than so many ticks. */
    boolean fights(UUID player, int now, int ticks) {
        Fighter f = fighters.get(player);
        return f != null && now - f.last <= ticks;
    }
}
