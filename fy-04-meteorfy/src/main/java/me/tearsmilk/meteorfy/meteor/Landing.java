package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import org.bukkit.Location;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.logging.Level;

/**
 * Everything the impact needs, prepared while the meteorite is still in the air: the place is
 * checked again, the blocks are planned, the originals are read and the crater file is written.
 * A big one would hold the server for a moment if all of it happened in the tick of the impact.
 * The zone is frozen meanwhile.
 */
final class Landing {

    private final MeteorFyPlugin plugin;
    private final Meteor meteor;
    private final Site site;
    private final Random random = new Random();
    private final double turn = random.nextDouble() * Math.PI * 2;
    private final List<Cell> captured = new ArrayList<>();
    private final Set<Long> guarded = new HashSet<>();
    private int piece;
    private int cell;

    final List<Pieces.Piece> pieces = new ArrayList<>();
    List<Cell> plan;
    volatile Journal journal;
    /** Why it cannot land, or null. */
    volatile String bad;
    volatile boolean ready;

    Landing(MeteorFyPlugin plugin, Meteor meteor) {
        this.plugin = plugin;
        this.meteor = meteor;
        this.site = meteor.site;
    }

    void start() {
        // The place was checked minutes ago; other plugins may have changed it since.
        plugin.terrain().check(site, plugin.sched(), reason -> {
            if (reason != null) {
                end("the landing place has changed: " + reason);
            } else {
                plugin.sched().steps(site.at(0), this::step);
            }
        });
    }

    private void end(String reason) {
        bad = reason;
        ready = true;
    }

    private boolean step() {
        if (meteor.state() == Meteor.State.OVER) {
            return false;
        }
        try {
            return next();
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "Could not prepare the landing", e);
            end("internal error");
            return false;
        }
    }

    /** @return whether there is more to do */
    private boolean next() {
        if (plan == null) {
            plan = site.form.cells(meteor.type, site.x, site.y, site.z, random);
            return true;
        }
        int count = plugin.getConfig().getBoolean("impact.break", true) ? Pieces.count(site.form.size) : 0;
        if (piece < count) {
            Pieces.plan(site, meteor.type, plugin.terrain(), this::usable, piece++, turn, pieces, guarded, random);
            if (piece == count) {
                site.guard(guarded);
                pieces.forEach(p -> plan.addAll(p.cells));
            }
            return true;
        }
        int to = Math.min(plan.size(), cell + CraterStore.PER_TICK);
        plugin.craters().capture(site.world, plan.subList(cell, to), captured);
        cell = to;
        if (cell < plan.size()) {
            return true;
        }
        plugin.sched().async(this::save);
        return false;
    }

    private boolean usable(Location at) {
        return site.world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4) && plugin.sched().owns(at)
                && !plugin.terrain().mountain(site.world, at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    private void save() {
        Journal j = new Journal(meteor.id, site.world.getName(), site.world.getUID(), captured);
        try {
            plugin.craters().save(j);
            journal = j;
            ready = true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not write the crater file, the meteorite is cancelled", e);
            end("disk error");
        }
    }
}
