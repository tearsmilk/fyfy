package me.tearsmilk.startyfy.premium;

/** A player, logged in with his password, has asked to bind his name and is about to join again. */
final class Pending {

    final String name;
    /** What he plays under now. */
    final java.util.UUID id;
    final String ip;
    final long until;

    Pending(String name, java.util.UUID id, String ip, long until) {
        this.name = name;
        this.id = id;
        this.ip = ip;
        this.until = until;
    }
}
