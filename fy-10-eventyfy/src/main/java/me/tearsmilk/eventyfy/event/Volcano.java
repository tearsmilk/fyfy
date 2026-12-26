package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.terrain.Mountain;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import org.bukkit.Location;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** One event from the search to the restored land. Fields may be read on any thread; only {@link VolcanoService} moves the phase. */
public final class Volcano {

    /** Short and unique also after restarts; used in file names and entity tags. */
    public final String id = UUID.randomUUID().toString().substring(0, 8);
    /** Also says which event it is: kind.event, kind.play. */
    public final VolcanoKind kind;
    public final Request request;
    public final long created = System.currentTimeMillis();
    /** Players in the zone, counted every second; at the eruption the amount of loot depends on it. */
    public volatile int players;
    /** What each player has picked up. */
    public final Score score = new Score();
    /** For the Play of the kind: its own object of this event. */
    public volatile Object eruption;
    private volatile Place place;
    private volatile Mountain mountain;
    private volatile Phase phase = Phase.SEARCHING;
    /** When the phase should end; 0 while it ends by itself (search, growth, sinking). */
    volatile long phaseEnds;
    volatile long phaseBegan = System.currentTimeMillis();
    /** started() or failed() has been called. */
    final AtomicBoolean answered = new AtomicBoolean();
    /** The size that fitted. */
    volatile TerrainSpec spec;
    /** Mountains.prepare() has not answered yet. Global thread. */
    boolean preparing;

    Volcano(VolcanoKind kind, Request request) {
        this.kind = kind;
        this.request = request;
    }

    /** Null while searching. */
    public Place place() {
        return place;
    }

    void place(Place p) {
        place = p;
    }

    /** Null until it is planned (during TREMOR); always there from GROWTH on. */
    public Mountain mountain() {
        return mountain;
    }

    void mountain(Mountain m) {
        mountain = m;
    }

    public Phase phase() {
        return phase;
    }

    /** Is the location in the zone of this event (at any height)? False while searching. */
    public boolean inZone(Location l) {
        Place p = place;
        return p != null && phase != Phase.OVER && p.inZone(l);
    }

    synchronized boolean move(Phase from, Phase to) {
        if (phase != from) {
            return false;
        }
        set(to);
        return true;
    }

    /** @return the phase it was in */
    synchronized Phase force(Phase to) {
        Phase was = phase;
        set(to);
        return was;
    }

    private void set(Phase to) {
        phaseBegan = System.currentTimeMillis();
        phaseEnds = 0;
        phase = to;
    }

    /** Seconds to the end of the phase, 0 when it ends by itself. */
    public int secondsLeft() {
        long e = phaseEnds;
        return e == 0 ? 0 : (int) Math.max(0, (e - System.currentTimeMillis() + 999) / 1000);
    }

    /** Part of the phase that is over, 0..1. */
    public double progress() {
        long e = phaseEnds;
        Mountain m = mountain;
        if (e == 0) {
            return m != null && (phase == Phase.GROWTH || phase == Phase.SINKING) ? m.progress() : 0;
        }
        return Math.max(0, Math.min(1, (System.currentTimeMillis() - phaseBegan) / (double) Math.max(1, e - phaseBegan)));
    }
}
