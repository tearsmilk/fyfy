package me.tearsmilk.startyfy.premium;

/** Why a connection has to prove its licence. */
final class Check {

    enum Kind {
        /** The name is bound: nobody else gets in. */
        BOUND,
        /** The owner of the name has asked to bind it. */
        LINK,
        /** A new name of a licence that is bound under its old one. */
        RENAMED,
        /** A new name that belongs to some licence, and the owner of the server protects those. */
        FRESH
    }

    final Kind kind;
    /** What the client calls itself. */
    final String name;
    final Bond bond;
    final Pending pending;

    Check(Kind kind, String name, Bond bond, Pending pending) {
        this.kind = kind;
        this.name = name;
        this.bond = bond;
        this.pending = pending;
    }
}
