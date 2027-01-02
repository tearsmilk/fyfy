package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.net.Channels;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Counts wrong passwords. Separately for an address, for a name from one address, and for a name from everywhere.
 * The last one never locks out the address the owner used before, so that nobody can lock a player out of his own name.
 */
public final class Tries {

    private static final class Count {
        int wrong;
        long last;
        long until;
    }

    private final Map<String, Count> counts = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    volatile int perPair = 8;
    volatile int perAddress = 20;
    volatile int perName = 40;
    volatile int perSeat = 5;
    volatile long memory = 15 * 60_000;
    volatile long lock = 10 * 60_000;

    public Tries(LongSupplier clock) {
        this.clock = clock;
    }

    /** @return milliseconds until this address may try this name again, 0 = now */
    public long locked(String name, String address, boolean ownersAddress) {
        String ip = Channels.net(address);
        String wide = Channels.wide(address);
        long until = Math.max(until("ip " + ip), until("pair " + name + " " + ip));
        if (!ownersAddress) {
            until = Math.max(until, Math.max(until("wide " + wide), until("widepair " + name + " " + wide)));
            Count free = counts.get("free " + name + " " + wide);
            if (free != null && free.wrong >= 2 && clock.getAsLong() - free.last <= memory) { // two tries stay for an owner who comes from somewhere new
                until = Math.max(until, until("name " + name));
            }
        }
        return Math.max(0, until - clock.getAsLong());
    }

    private long until(String key) {
        Count c = counts.get(key);
        return c == null ? 0 : c.until;
    }

    public void wrong(String name, String address) {
        String ip = Channels.net(address);
        String wide = Channels.wide(address);
        add("free " + name + " " + wide, Integer.MAX_VALUE);
        if (!wide.equals(ip)) { // IPv6: a renter can have 65536 networks, together they get three times as much as one
            add("widepair " + name + " " + wide, perPair * 3);
            add("wide " + wide, perAddress * 3);
        }
        add("pair " + name + " " + ip, perPair);
        add("ip " + ip, perAddress);
        add("name " + name, perName);
    }

    private void add(String key, int max) {
        long now = clock.getAsLong();
        counts.compute(key, (k, was) -> {
            Count c = new Count();
            if (was != null && (now - was.last <= memory || now <= was.until)) {
                c.wrong = was.wrong;
                c.until = was.until;
            }
            c.last = now;
            if (++c.wrong >= max) {
                c.until = now + lock;
                c.wrong = 0;
            }
            return c;
        });
    }

    /** Somebody has kept a name busy until the time was over or he left. */
    public void idled(String name, String ip) {
        add("seat " + name + " " + Channels.net(ip), perSeat);
    }

    /** @return milliseconds until this address may sit down under this name again */
    public long idle(String name, String ip) {
        return Math.max(0, until("seat " + name + " " + Channels.net(ip)) - clock.getAsLong());
    }

    /** The right password. The address keeps its count: one own account must not buy new tries for other names. */
    public void right(String name, String ip) {
        counts.remove("pair " + name + " " + Channels.net(ip));
        counts.remove("seat " + name + " " + Channels.net(ip));
        counts.remove("free " + name + " " + Channels.wide(ip));
    }

    /** @param what a name (lower case) or an address */
    public boolean unlock(String what) {
        String net = Channels.net(what);
        String wide = Channels.wide(what);
        return counts.keySet().removeIf(k -> k.endsWith(" " + net) || k.endsWith(" " + wide) || k.matches("(pair|seat|free|widepair) \\Q" + what + "\\E .*"));
    }

    public void clean() {
        long now = clock.getAsLong();
        counts.values().removeIf(c -> now - c.last > memory && now > c.until);
    }
}
