package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A protected box, or the settings of a whole world (box = null). Place and name never change: a claim that is made
 * bigger is replaced. People and flags are read by any thread, changes make new collections.
 */
public final class Claim {

    public final String name;
    public final String world;
    public final Box box;
    public final long made;
    /** The block that made it: x, y, z; null for claims of the axe. */
    public final int[] block;
    /** Which of the private blocks it was, or null. */
    volatile String kind;
    /** What the special explosives have taken from its block. */
    volatile int wear;
    /** Durability bought on top of the one of its block (/ps upgrade). */
    volatile int bonus;
    /** The material its block was placed as; null for claims placed before it was written down. */
    volatile String material;
    /** Claims merged with /ps merge share this id (and their people, rules, home and upgrades); null = alone. */
    volatile String group;
    /** Upgrades of the shop and when each ends, in milliseconds since 1970. A new map for every change. */
    volatile Map<String, Long> boosts = Collections.emptyMap();
    /** A claim with a higher number decides where claims overlap; with equal numbers the smaller claim. */
    public volatile int priority;
    /** x, y, z, yaw, pitch or null. */
    public volatile double[] home;
    private volatile Set<UUID> owners = Collections.emptySet();
    private volatile Set<UUID> members = Collections.emptySet();
    private volatile Map<Flag, String> flags = Collections.emptyMap();

    public Claim(String name, String world, Box box, long made, int[] block) {
        this.name = name;
        this.world = world;
        this.box = box;
        this.made = made;
        this.block = block;
    }

    /** The same claim with another place or name. */
    Claim moved(String newName, Box newBox) {
        Claim c = new Claim(newName, world, newBox, made, block);
        c.priority = priority;
        c.kind = kind;
        c.wear = wear;
        c.bonus = bonus;
        c.material = material;
        c.group = group;
        c.boosts = boosts;
        c.home = home != null && newBox.contains((int) Math.floor(home[0]), (int) Math.floor(home[1]), (int) Math.floor(home[2])) ? home : null;
        c.owners = owners;
        c.members = members;
        c.flags = flags;
        return c;
    }

    /** The same people, rules, home and upgrades as another claim of its group. */
    void share(Claim from) {
        owners = from.owners;
        members = from.members;
        flags = from.flags;
        home = from.home;
        boosts = from.boosts;
        priority = from.priority;
    }

    /** Owners and members of another claim joined into these ones. */
    void join(Claim other) {
        Set<UUID> o = new LinkedHashSet<>(owners);
        o.addAll(other.owners);
        Set<UUID> m = new LinkedHashSet<>(members);
        m.addAll(other.members);
        m.removeAll(o);
        owners = Collections.unmodifiableSet(o);
        members = Collections.unmodifiableSet(m);
        if (home == null) {
            home = other.home;
        }
    }

        public Set<UUID> owners() {
        return owners;
    }

    public Set<UUID> members() {
        return members;
    }

    public boolean owns(UUID id) {
        return owners.contains(id);
    }

    /** Owner or member. */
    public boolean has(UUID id) {
        return owners.contains(id) || members.contains(id);
    }

    synchronized boolean owner(UUID id, boolean in) {
        Set<UUID> next = new LinkedHashSet<>(owners);
        boolean changed = in ? next.add(id) : next.remove(id);
        owners = Collections.unmodifiableSet(next);
        if (in) {
            member(id, false);
        }
        return changed;
    }

    synchronized boolean member(UUID id, boolean in) {
        if (in && owners.contains(id)) {
            return false;
        }
        Set<UUID> next = new LinkedHashSet<>(members);
        boolean changed = in ? next.add(id) : next.remove(id);
        members = Collections.unmodifiableSet(next);
        return changed;
    }

    /** One takes the place of the other. @return whether the first was here */
    synchronized boolean move(UUID from, UUID to) {
        if (from.equals(to) || !has(from)) {
            return false;
        }
        Set<UUID> nextOwners = new LinkedHashSet<>();
        owners.forEach(i -> nextOwners.add(i.equals(from) ? to : i));
        Set<UUID> nextMembers = new LinkedHashSet<>();
        members.forEach(i -> nextMembers.add(i.equals(from) ? to : i));
        nextMembers.removeAll(nextOwners);
        owners = Collections.unmodifiableSet(nextOwners);
        members = Collections.unmodifiableSet(nextMembers);
        return true;
    }

    /** What was set here, or null. */
    public String flag(Flag f) {
        return flags.get(f);
    }

    public Map<Flag, String> flags() {
        return flags;
    }

    /** @param value "allow", "deny", a text, or null to forget it */
    synchronized void flag(Flag f, String value) {
        Map<Flag, String> next = new EnumMap<>(Flag.class);
        next.putAll(flags);
        if (value == null) {
            next.remove(f);
        } else {
            next.put(f, value);
        }
        flags = Collections.unmodifiableMap(next);
    }

    /** Whether both belong to one owner, so that water, pistons and hoppers may work across the border. */
    boolean sameOwner(Claim other) {
        if (other == this) {
            return true;
        }
        for (UUID id : owners) {
            if (other.owners.contains(id)) {
                return true;
            }
        }
        return false;
    }
}
