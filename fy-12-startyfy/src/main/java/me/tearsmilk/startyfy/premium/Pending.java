package me.tearsmilk.startyfy.premium;

/** A player, logged in with his password, has asked to bind his name and is about to join again. */
final class Pending {

    final String name;
    final String ip;
    final long until;

    Pending(String name, String ip, long until) {
        this.name = name;
        this.ip = ip;
        this.until = until;
    }
}
