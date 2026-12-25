package me.tearsmilk.kitfy.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Something a player got. */
public final class Delivery {

    public String id;
    public long time;
    public UUID player;
    public String name;
    /** kit, bundle, buy, box, admin, first, again (after a crash), settled (paid just before one). */
    public String kind;
    /** The kit, or the id of the bundle that was used. */
    public String ref;
    /** The kit whose commands run next, empty when there are none. */
    public String commands = "";
    /** What went into the inventory. */
    public List<Part> inventory = new ArrayList<>();
    /** What went into the box because there was no room. */
    public List<Part> box = new ArrayList<>();

    String line() {
        return DayLog.line("G", id, time, player, name, kind, ref, commands, Part.text(inventory), Part.text(box));
    }

    /** @throws RuntimeException when it is not a whole line */
    static Delivery read(String[] f) {
        Delivery d = new Delivery();
        d.id = f[1];
        d.time = Long.parseLong(f[2]);
        d.player = UUID.fromString(f[3]);
        d.name = f[4];
        d.kind = f[5];
        d.ref = f[6];
        d.commands = f[7];
        d.inventory = Part.read(f[8]);
        d.box = Part.read(f[9]);
        return d;
    }
}
