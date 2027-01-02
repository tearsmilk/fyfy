package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.api.TagCause;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Combat state of one player. Read from any thread. */
public final class Tag {

    public final UUID id;
    public final String name;
    private static final class Foe {
        final String name;
        final TagCause cause;
        final long until;

        Foe(String name, TagCause cause, long until) {
            this.name = name;
            this.cause = cause;
            this.until = until;
        }
    }

    /** The one who hit last is the last one. */
    private final Map<UUID, Foe> opponents = new LinkedHashMap<>();
    private volatile long until;
    /** Opponents do not run out any more. */
    private boolean frozen;
    private volatile int total;
    private volatile UUID opponent;
    private volatile String opponentName;
    private volatile TagCause cause;

    Tag(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    /** Time that does not jump when the system clock is changed. */
    public static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    synchronized void hit(UUID enemy, String enemyName, TagCause why, int seconds) {
        long end = now() + seconds * 1000L;
        frozen = false;
        if (end >= until) {
            until = end;
            total = seconds;
        }
        // a mob does not push a real opponent out of the display
        if (enemy != null) {
            opponents.remove(enemy);
            opponents.put(enemy, new Foe(enemyName, why, end));
            opponent = enemy;
            opponentName = enemyName;
            cause = why;
        } else {
            refresh();
            if (opponent == null) {
                cause = why;
            }
        }
    }

    /** While the fight goes on, only those whose own time has not run out are opponents. */
    private void refresh() {
        long now = now();
        if (frozen || until <= now) {
            return; // it is over: the last opponent stays known
        }
        opponents.values().removeIf(foe -> foe.until <= now);
        if (opponent == null || opponents.containsKey(opponent)) {
            return;
        }
        opponent = null;
        opponentName = null;
        for (Map.Entry<UUID, Foe> e : opponents.entrySet()) {
            opponent = e.getKey();
            opponentName = e.getValue().name;
            cause = e.getValue().cause;
        }
    }

    /** The state as it is now, for a player who has left: nothing in it runs out later. */
    public synchronized Tag copy() {
        refresh();
        Tag copy = new Tag(id, name);
        copy.until = until;
        copy.total = total;
        copy.opponent = opponent;
        copy.opponentName = opponentName;
        copy.cause = cause;
        copy.frozen = true;
        return copy;
    }

    /** @return true when nobody else is left to fight */
    synchronized boolean drop(UUID enemy) {
        if (opponents.remove(enemy) == null) {
            return false;
        }
        long now = now();
        opponents.values().removeIf(foe -> foe.until <= now);
        if (opponents.isEmpty()) {
            frozen = true; // the name of the last one is still needed for the farewell
            return true;
        }
        refresh();
        return false;
    }

    public synchronized int opponents() {
        long now = now();
        opponents.values().removeIf(foe -> foe.until <= now);
        return opponents.size();
    }

    public boolean active() {
        return until > now();
    }

    public long millisLeft() {
        return Math.max(0L, until - now());
    }

    /** Rounded up: "1" is shown until the very end. */
    public int secondsLeft() {
        return (int) ((millisLeft() + 999L) / 1000L);
    }

    /** From 1 at the last hit down to 0. */
    public double progress() {
        return Math.max(0D, Math.min(1D, millisLeft() / (total * 1000D)));
    }

    public synchronized UUID opponent() {
        refresh();
        return opponent;
    }

    public synchronized String opponentName() {
        refresh();
        return opponentName;
    }

    public TagCause cause() {
        return cause;
    }
}
