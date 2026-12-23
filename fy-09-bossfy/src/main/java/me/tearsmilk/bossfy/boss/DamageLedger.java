package me.tearsmilk.bossfy.boss;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The health of a boss and who took it. Always true: the sum of all counted damage plus the
 * health left equals the maximum. So overkill counts for nobody, and health the boss gets back
 * is taken off everybody's part in the same proportion: hitting a healing boss for hours gives nothing extra.
 */
public final class DamageLedger {

    public static final class Share {
        public final UUID id;
        public final String name;
        public final double damage;
        /** 0..1 of the damage of all players. */
        public final double part;
        /** From 1. */
        public final int place;

        Share(UUID id, String name, double damage, double part, int place) {
            this.id = id;
            this.name = name;
            this.damage = damage;
            this.part = part;
            this.place = place;
        }
    }

    private static final class Entry {
        String name;
        double damage;
        long order;
    }

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private double max;
    private double health;
    private long clock;

    public DamageLedger(double max) {
        this.max = Math.max(1, max);
        this.health = this.max;
    }

    /** @return the damage that was really dealt: never more than the health that was left */
    public synchronized double hit(UUID player, String name, double damage) {
        if (!(damage > 0) || Double.isInfinite(damage)) {
            return 0;
        }
        double real = Math.min(damage, health);
        if (real <= 0) {
            return 0;
        }
        health = real == health ? 0 : health - real;
        Entry e = entries.computeIfAbsent(player, k -> new Entry());
        e.name = name;
        e.damage += real;
        e.order = ++clock;
        return real;
    }

    /** @return the health that was really added */
    public synchronized double heal(double amount) {
        double lost = max - health;
        double real = Math.min(amount, lost);
        if (!(real > 0) || health <= 0) {
            return 0;
        }
        double keep = (lost - real) / lost;
        entries.values().forEach(e -> e.damage *= keep);
        health += real;
        return real;
    }

    /** One more fighter came: the boss gets more health, undamaged. */
    public synchronized void grow(double amount) {
        if (amount > 0 && health > 0) {
            max += amount;
            health += amount;
        }
    }

    public synchronized double health() {
        return health;
    }

    public synchronized double max() {
        return max;
    }

    public synchronized double fraction() {
        return health / max;
    }

    public synchronized boolean dead() {
        return health <= 0;
    }

    public synchronized boolean has(UUID player) {
        return entries.containsKey(player);
    }

    /** The biggest first. With equal damage the one who reached it earlier is higher. */
    public synchronized List<Share> ranking() {
        List<Map.Entry<UUID, Entry>> sorted = new ArrayList<>(entries.entrySet());
        sorted.sort((a, b) -> {
            int c = Double.compare(b.getValue().damage, a.getValue().damage);
            return c != 0 ? c : Long.compare(a.getValue().order, b.getValue().order);
        });
        double sum = 0;
        for (Map.Entry<UUID, Entry> e : sorted) {
            sum += e.getValue().damage;
        }
        List<Share> out = new ArrayList<>();
        for (Map.Entry<UUID, Entry> e : sorted) {
            double d = e.getValue().damage;
            out.add(new Share(e.getKey(), e.getValue().name, d, sum <= 0 ? 0 : d / sum, out.size() + 1));
        }
        return out;
    }

    /** Null when the player has not hit the boss. */
    public Share share(UUID player) {
        for (Share s : ranking()) {
            if (s.id.equals(player)) {
                return s;
            }
        }
        return null;
    }
}
