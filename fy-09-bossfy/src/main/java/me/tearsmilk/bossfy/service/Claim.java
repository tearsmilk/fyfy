package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.util.ItemCodec;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Something that belongs to a player and has not reached him yet. */
public final class Claim {

    public enum Kind { ITEM, MONEY, COMMAND }

    enum State {
        /** Can be taken. */
        READY,
        /** On its way to the player right now. */
        BUSY,
        /** Money that was being paid when the server died: {@link Claims#settle} finds out whether it arrived. */
        UNSURE
    }

    public final String id;
    /** Another one when he gets a new id. */
    public volatile UUID player;
    public final Kind kind;
    /** The item as text, the amount, or the command. */
    public final String data;
    public final String currency;
    /** Where it comes from, raw text: the name of a boss or a line of the messages. */
    public final String source;
    public final long since;
    /** What a menu shows for a command, raw text. */
    public final String label;

    volatile State state = State.READY;
    volatile double before;
    private ItemStack item;

    public Claim(String id, UUID player, Kind kind, String data, String currency, String source, long since, String label) {
        this.id = id;
        this.player = player;
        this.kind = kind;
        this.data = data;
        this.currency = currency == null ? "" : currency;
        this.source = source == null ? "" : source;
        this.since = since;
        this.label = label == null ? "" : label;
    }

    static Claim item(String id, UUID player, ItemStack item, String source) {
        return new Claim(id, player, Kind.ITEM, ItemCodec.write(item), "", source, System.currentTimeMillis(), "");
    }

    /** A copy, or null when this server cannot read the item. */
    public synchronized ItemStack item() {
        if (item == null) {
            item = ItemCodec.read(data);
        }
        return item == null ? null : item.clone();
    }

    public double amount() {
        return Double.parseDouble(data);
    }

    String line() {
        return Journal.line("+", id, player, kind, data, currency, source, since, label);
    }

    static Claim read(String[] f) {
        return new Claim(f[1], UUID.fromString(f[2]), Kind.valueOf(f[3]), f[4], f[5], f[6], Long.parseLong(f[7]), f[8]);
    }
}
