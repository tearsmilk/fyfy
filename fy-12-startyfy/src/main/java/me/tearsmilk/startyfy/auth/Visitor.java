package me.tearsmilk.startyfy.auth;

import org.bukkit.entity.Player;

import java.util.concurrent.atomic.AtomicBoolean;

/** One visit of a player, from the join to the quit. */
final class Visitor {

    final Player player;
    final String name;
    final String ip;
    final long since = System.currentTimeMillis();
    volatile boolean passed;
    /** The password was right, he is on his way back. */
    volatile boolean leaving;
    /** A password of his is being checked right now: one at a time. */
    final AtomicBoolean busy = new AtomicBoolean();
    /** Wrong passwords in this visit. Only while busy. */
    int wrong;
    volatile long nextTry;
    /** What he has to type first, or null. */
    volatile String captcha;
    /** He stands at the waiting place and has to be brought back. */
    volatile boolean moved;
    /** The tick of his join: the server may put him back on the animal he left on. */
    volatile boolean arriving = true;
    /** What the server put him on in that tick. */
    volatile org.bukkit.entity.Entity seat;
    /** Another connection was let in in his place. */
    volatile boolean replaced;
    volatile Runnable timer = () -> { };

    Visitor(Player player, String ip) {
        this.player = player;
        this.name = player.getName();
        this.ip = ip;
    }
}
