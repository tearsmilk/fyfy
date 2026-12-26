package me.tearsmilk.startyfy.premium;

import me.tearsmilk.startyfy.util.Skin;

import java.util.UUID;

/** What becomes of a connection. */
final class Verdict {

    /** What the client reads when it is turned away; null = let it in. */
    final String kick;
    /** The name it plays under. */
    final String name;
    /** The licence it plays under. */
    final UUID id;
    /** As Mojang has signed it, or null. */
    final Skin skin;
    /** false = the password decides (the owner of the server has allowed that while the session servers are down) */
    final boolean proven;

    private Verdict(String kick, String name, UUID id, Skin skin, boolean proven) {
        this.kick = kick;
        this.name = name;
        this.id = id;
        this.skin = skin;
        this.proven = proven;
    }

    static Verdict in(String name, UUID id, Skin skin) {
        return new Verdict(null, name, id, skin, true);
    }

    static Verdict password(String name, UUID id) {
        return new Verdict(null, name, id, null, false);
    }

    static Verdict out(String text) {
        return new Verdict(text, null, null, null, false);
    }
}
