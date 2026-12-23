package me.tearsmilk.startyfy.service;

import org.bukkit.entity.Player;

/** Names bound to a licence, as the login module sees them. */
public interface Licences {

    /** Whether this connection has proved that it belongs to the licence of the name: then no password is asked. */
    boolean proven(Player player);

    /** Whether the server has just checked a connection with this name and address, which is about to join. */
    boolean arriving(String name, String ip);

    boolean bound(String name);

    /** The licence this name is bound to, or null. Any thread. */
    default java.util.UUID licence(String name) {
        return null;
    }
}
