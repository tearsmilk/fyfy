package me.tearsmilk.bossfy.arena;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;

import java.util.Collections;
import java.util.List;
import java.util.Random;

/** A place for fights. Fields change only through {@link ArenaRegistry#change}; reading is safe from any thread. */
public final class Arena {

    public final String id;
    public final String world;
    public final Cuboid box;
    /** Built by the plugin: the original terrain is kept in built/ID.yml. */
    public final boolean built;

    volatile Spot boss;
    volatile Spot exit;
    /** The exit may be in another world, for example at the spawn of the server. */
    volatile String exitWorld;
    volatile List<Spot> entries = Collections.emptyList();
    volatile boolean enabled = true;
    volatile Boolean pvp;
    /** Null: not built by the plugin, or before there were styles. */
    volatile Style style;
    volatile List<String> bosses = Collections.emptyList();
    /** The ready-made arena is being built or taken down. */
    volatile boolean working;

    public Arena(String id, String world, Cuboid box, boolean built) {
        this.id = id;
        this.world = world;
        this.box = box;
        this.built = built;
    }

    /** Null while the world is not loaded. */
    public World world() {
        return Bukkit.getWorld(world);
    }

    public Location bossSpot() {
        World w = world();
        return w == null || boss == null ? null : boss.in(w);
    }

    /** Where players are sent after a fight, or null: the spawn of the world. */
    public Location exitSpot() {
        World w = exitWorld == null ? world() : Bukkit.getWorld(exitWorld);
        return w == null || exit == null ? null : exit.in(w);
    }

    public Location randomEntry(Random random) {
        World w = world();
        List<Spot> all = entries;
        return w == null || all.isEmpty() ? bossSpot() : all.get(random.nextInt(all.size())).in(w);
    }

    public List<Spot> entries() {
        return entries;
    }

    /** The look of a ready-made arena, null for others. */
    public Style style() {
        return !built ? null : style == null ? Style.CLASSIC : style;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean working() {
        return working;
    }

    /** Null: as in config.yml. */
    public Boolean pvp() {
        return pvp;
    }

    /** Ids of bosses that may appear here; empty: all. */
    public List<String> bosses() {
        return bosses;
    }

    public boolean allows(String boss) {
        return bosses.isEmpty() || bosses.contains(boss);
    }

    /** Can hold a fight right now, apart from being busy. */
    public boolean ready() {
        return enabled && !working && boss != null && world() != null;
    }

    public boolean contains(Location at) {
        return at != null && at.getWorld() != null && at.getWorld().getName().equals(world) && box.contains(at, 0);
    }

    public boolean contains(Entity e) {
        return contains(e.getLocation());
    }

    public boolean contains(Block b) {
        return b.getWorld().getName().equals(world) && box.contains(b.getX(), b.getY(), b.getZ(), 0);
    }

    public BoundingBox bounds() {
        return new BoundingBox(box.minX, box.minY, box.minZ, box.maxX + 1, box.maxY + 1, box.maxZ + 1);
    }

    /** The middle of the floor area; tasks of the fight run on the thread that owns it. */
    public Location center() {
        return new Location(world(), (box.minX + box.maxX + 1) / 2D, (box.minY + box.maxY + 1) / 2D, (box.minZ + box.maxZ + 1) / 2D);
    }

    /** The same place, moved inside so that something of this half width stays in the arena. */
    public Location clamp(Location at, double margin) {
        Location l = at.clone();
        l.setX(Math.max(box.minX + margin, Math.min(box.maxX + 1 - margin, l.getX())));
        l.setZ(Math.max(box.minZ + margin, Math.min(box.maxZ + 1 - margin, l.getZ())));
        l.setY(Math.max(box.minY, Math.min(box.maxY, l.getY())));
        return l;
    }
}
