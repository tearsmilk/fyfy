package me.tearsmilk.skillsfy.logic;

import java.util.HashMap;
import java.util.Map;

/** Energy and cooldowns of one player. Time comes from outside, in milliseconds. */
public final class Pool {

    private double energy;
    private long at;
    private final Map<String, Long> ready = new HashMap<>();
    private final Map<String, Long> until = new HashMap<>();

    public Pool(double energy, long now) {
        this.energy = energy;
        this.at = now;
    }

    public synchronized double energy(double max, double perSecond, long now) {
        energy = Math.max(0, Math.min(max, energy + Math.max(0, now - at) / 1000D * perSecond));
        at = now;
        return energy;
    }

    /** @return false and nothing changes when there is not enough */
    public synchronized boolean spend(double amount, double max, double perSecond, long now) {
        if (energy(max, perSecond, now) + 1e-9 < amount) {
            return false;
        }
        energy = Math.max(0, energy - amount);
        return true;
    }

    public synchronized void add(double amount) {
        energy = Math.max(0, energy + amount);
    }

    /** Milliseconds until the perk may be used again, 0 = now. */
    public synchronized long wait(String perk, long now) {
        return Math.max(0, ready.getOrDefault(perk, 0L) - now);
    }

    public synchronized void cooldown(String perk, long millis, long now) {
        if (millis > 0) {
            ready.put(perk, now + millis);
        }
    }

    /** Makes the waiting for everything shorter. */
    public synchronized void hurry(long millis) {
        ready.replaceAll((k, v) -> v - millis);
    }

    public synchronized void run(String perk, long millis, long now) {
        until.put(perk, now + millis);
    }

    public synchronized long left(String perk, long now) {
        return Math.max(0, until.getOrDefault(perk, 0L) - now);
    }

    public synchronized void stop(String perk) {
        until.remove(perk);
    }
}
