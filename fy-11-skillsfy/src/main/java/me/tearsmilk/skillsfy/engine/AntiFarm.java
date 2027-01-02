package me.tearsmilk.skillsfy.engine;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Finds out who gets XP without playing. Remembers only since the start of the server. Any thread. */
final class AntiFarm {

    private static final long HOUR = 3_600_000L;

    /** A counter that empties itself: value of the last hour, falling evenly. */
    private static final class Bucket {
        double value;
        long time;

        double now(long now) {
            value = Math.max(0, value - value * Math.min(1, (now - time) / (double) HOUR));
            time = now;
            return value;
        }
    }

    /** XP of a skill since the beginning of his hour. */
    private static final class Hour {
        long start;
        double xp;
        boolean told;
    }

    /** Things done again and again at the same place. */
    private static final class Place {
        UUID world;
        double x;
        double y;
        double z;
        float yaw;
        float pitch;
        int count;
        long time;
    }

    private static final class Who {
        final Map<String, Hour> hours = new HashMap<>();
        final Map<String, Place> places = new HashMap<>();
        final Map<UUID, Bucket> victims = new HashMap<>();
        volatile long used;
    }

    private final ConcurrentHashMap<UUID, Who> all = new ConcurrentHashMap<>();
    private Map<String, Double> perHour = new HashMap<>();
    private double overLimit;
    private int placeKills;
    private double placeRadius;
    private long placeMillis;
    private double placeFactor;
    private int fishSame;
    private double victimPerHour;

    void configure(FileConfiguration config) {
        Map<String, Double> limits = new HashMap<>();
        ConfigurationSection y = config.getConfigurationSection("anti-farm.per-hour");
        if (y != null) {
            y.getKeys(false).forEach(k -> limits.put(k.toLowerCase(Locale.ROOT), y.getDouble(k)));
        }
        perHour = limits;
        overLimit = config.getDouble("anti-farm.over-limit");
        placeKills = config.getInt("anti-farm.same-place.kills");
        placeRadius = config.getDouble("anti-farm.same-place.radius");
        placeMillis = config.getInt("anti-farm.same-place.minutes") * 60_000L;
        placeFactor = config.getDouble("anti-farm.same-place.factor");
        fishSame = config.getInt("anti-farm.fishing-same-look");
        victimPerHour = config.getDouble("pvp.damage-per-victim-hour");
    }

    private Who who(UUID id) {
        Who w = all.computeIfAbsent(id, i -> new Who());
        w.used = System.currentTimeMillis();
        return w;
    }

    /**
     * What is left of an amount after the limit of the hour. Counts it.
     * @param told gets true once when the limit has just been reached
     */
    double limit(UUID id, String skill, double amount, boolean[] told) {
        double max = perHour.getOrDefault(skill, perHour.getOrDefault("default", 0.0));
        if (max <= 0) {
            return amount;
        }
        Who w = who(id);
        long now = System.currentTimeMillis();
        synchronized (w) {
            Hour h = w.hours.computeIfAbsent(skill, s -> new Hour());
            if (now - h.start >= HOUR) {
                h.start = now;
                h.xp = 0;
                h.told = false;
            }
            double full = Math.max(0, Math.min(amount, max - h.xp));
            double got = full + (amount - full) * overLimit;
            h.xp += full;
            if (full < amount && !h.told) {
                h.told = true;
                told[0] = true;
            }
            return got;
        }
    }

    /** Again and again in the same small place (kill, fall). @return 1 or the smaller factor */
    double place(UUID id, String what, Location at) {
        if (placeKills <= 0) {
            return 1;
        }
        Who w = who(id);
        long now = System.currentTimeMillis();
        synchronized (w) {
            Place p = w.places.computeIfAbsent(what, s -> new Place());
            boolean near = at.getWorld().getUID().equals(p.world) && now - p.time < placeMillis
                    && Math.abs(at.getX() - p.x) <= placeRadius && Math.abs(at.getY() - p.y) <= placeRadius && Math.abs(at.getZ() - p.z) <= placeRadius;
            if (!near) {
                put(p, at);
                p.count = 0;
            }
            p.time = now;
            p.count++;
            return p.count > placeKills ? placeFactor : 1;
        }
    }

    private static void put(Place p, Location at) {
        p.world = at.getWorld().getUID();
        p.x = at.getX();
        p.y = at.getY();
        p.z = at.getZ();
        p.yaw = at.getYaw();
        p.pitch = at.getPitch();
    }

    /** Fishing without ever moving the head is a machine. */
    boolean fishing(UUID id, Location eyes) {
        if (fishSame <= 0) {
            return true;
        }
        Who w = who(id);
        synchronized (w) {
            Place p = w.places.computeIfAbsent("fish", s -> new Place());
            boolean same = eyes.getWorld().getUID().equals(p.world) && turn(eyes.getYaw(), p.yaw) < 2 && Math.abs(eyes.getPitch() - p.pitch) < 2;
            if (!same) {
                put(p, eyes);
                p.count = 0;
            }
            p.count++;
            return p.count <= fishSame;
        }
    }

    private static double turn(float a, float b) {
        double d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }

    /** Damage to the same player that still counts. */
    double victim(UUID id, UUID victim, double damage) {
        if (victimPerHour <= 0) {
            return damage;
        }
        Who w = who(id);
        synchronized (w) {
            Bucket b = w.victims.computeIfAbsent(victim, v -> new Bucket());
            double had = b.now(System.currentTimeMillis());
            double counts = Math.max(0, Math.min(damage, victimPerHour - had));
            b.value += counts;
            return counts;
        }
    }

    /** Whether one more kill of the same player counts; a killed one is worth less and less of the hour. */
    boolean kill(UUID id, UUID victim, int perHour) {
        Who w = who(id);
        synchronized (w) {
            Bucket b = w.victims.computeIfAbsent(victim, v -> new Bucket());
            if (b.now(System.currentTimeMillis()) + 1 > perHour + 0.5) {
                return false;
            }
            b.value++;
            return true;
        }
    }

    /** Forget those who were not here for more than an hour. */
    void clean() {
        long now = System.currentTimeMillis();
        all.values().removeIf(w -> now - w.used > HOUR);
    }
}
