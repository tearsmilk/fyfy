package me.tearsmilk.startyfy.premium;

/** What becomes of a connection. */
final class Verdict {

    /** What the client reads when it is turned away; null = let it in. */
    final String kick;
    /** The name it plays under. */
    final String name;
    /** false = the password decides (the owner of the server has allowed that while the session servers are down) */
    final boolean proven;

    private Verdict(String kick, String name, boolean proven) {
        this.kick = kick;
        this.name = name;
        this.proven = proven;
    }

    static Verdict in(String name) {
        return new Verdict(null, name, true);
    }

    static Verdict password(String name) {
        return new Verdict(null, name, false);
    }

    static Verdict out(String text) {
        return new Verdict(text, null, false);
    }
}
