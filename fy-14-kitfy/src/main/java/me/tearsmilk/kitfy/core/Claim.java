package me.tearsmilk.kitfy.core;

import java.util.UUID;

/** A kit that is about to be handed over: its cooldown runs already, the items are still to come. */
public final class Claim {

    public String id;
    public long time;
    public UUID player;
    public String name;
    public String kit;
    /** kit or buy: what the player gets for it. */
    public String kind;
    public double price;
    /** Who takes the money, empty when it is free. */
    public String economy = "";
    /** Just before the money was taken. After a crash it tells whether it was. */
    public double before;
    /** What was known before, for the case that nothing comes of it. */
    long oldLast;
    long[] oldPeriod;
    /** Begin of the period of the limit he claimed it in, 0 = none. */
    long period;
    boolean open;
    boolean written;
    /** Without the usual rules: nothing is remembered of it. */
    boolean free;

    String line() {
        return DayLog.line("C", id, time, player, name, kit, kind, price, economy, before, free ? 1 : 0, period);
    }

    /** @throws RuntimeException when it is not a whole line */
    static Claim read(String[] f) {
        Claim c = new Claim();
        c.id = f[1];
        c.time = Long.parseLong(f[2]);
        c.player = UUID.fromString(f[3]);
        c.name = f[4];
        c.kit = f[5];
        c.kind = f[6];
        c.price = Double.parseDouble(f[7]);
        c.economy = f[8];
        c.before = Double.parseDouble(f[9]);
        c.free = f[10].equals("1");
        c.period = Long.parseLong(f[11]);
        return c;
    }
}
