package me.tearsmilk.startyfy.identity;

import java.util.UUID;

/** Everything of a player goes from one UUID to another. */
public final class Move {

    public final long number;
    /** The name on this server, exactly. */
    public final String name;
    public final UUID from;
    public final UUID to;
    /** The binding is taken back. */
    public final boolean unlink;
    /** How the licence is called. */
    public final String licenceName;
    final boolean done;

    Move(long number, String name, UUID from, UUID to, boolean unlink, String licenceName, boolean done) {
        this.number = number;
        this.name = name;
        this.from = from;
        this.to = to;
        this.unlink = unlink;
        this.licenceName = licenceName;
        this.done = done;
    }

    Move done() {
        return new Move(number, name, from, to, unlink, licenceName, true);
    }
}
