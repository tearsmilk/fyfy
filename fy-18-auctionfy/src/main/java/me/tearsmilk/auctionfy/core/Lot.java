package me.tearsmilk.auctionfy.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Something that is on sale. No Bukkit.
 *
 * @param bids   it goes to whoever bids most when the time is over, else it has a price
 * @param server where it was put up
 * @param pebble it is the physical currency: it cannot leave its server
 * @param item   one piece of it, as bytes
 * @param full   only all pieces at once
 * @param price  of all pieces that are left; of a lot with bids the first bid
 * @param step   how much more every next bid is, 0 without bids
 * @param ladder who has bid, the lowest first
 * @param keep   seconds it waits in the box of the seller when nobody wants it, 0 = for ever
 */
public record Lot(long id, boolean bids, String server, boolean pebble, UUID seller, String sellerName, byte[] item, int amount, boolean full, long price, long step, List<Rung> ladder,
                  long created, long ends, long keep) {

    /** A bid. @param upto the last cell it covers; it covers all from the one after the bid before */
    public record Rung(UUID who, String name, int upto) {}

    public Lot {
        ladder = List.copyOf(ladder);
    }

    /** What so many pieces cost. All pieces cost what is left of the price, so nothing is lost in rounding. */
    public static long cost(long price, int amount, int n) {
        return n >= amount ? price : (price * n + amount - 1) / amount;
    }

    public long cost(int n) {
        return cost(price, amount, n);
    }

    /** For sorting: what one piece costs. */
    public double unit() {
        return (double) now() / amount;
    }

    /** The highest bid; null when there is none. */
    public Rung top() {
        return ladder.isEmpty() ? null : ladder.get(ladder.size() - 1);
    }

    /** The first cell nobody has. */
    public int free() {
        return ladder.isEmpty() ? 0 : top().upto() + 1;
    }

    /** Coins for a cell. */
    public long sum(int cell) {
        return price + step * cell;
    }

    /** What this player has to pay for a cell: whoever has the highest bid only pays what is on top. */
    public long price(UUID who, int cell) {
        return sum(cell) - (top() != null && top().who().equals(who) ? now() : 0);
    }

    /** What it costs now: the price, the highest bid, or the first bid when there is none. */
    public long now() {
        return bids && top() != null ? sum(top().upto()) : price;
    }

    /** Whose cell it is; null when it is free. */
    public Rung at(int cell) {
        return ladder.stream().filter(r -> r.upto() >= cell).findFirst().orElse(null);
    }

    static String write(List<Rung> ladder) {
        StringBuilder b = new StringBuilder();
        for (Rung r : ladder) {
            b.append(r.who).append(',').append(r.upto).append(',').append(r.name.replaceAll("[;,]", "")).append(';');
        }
        return b.toString();
    }

    static List<Rung> read(String text) {
        List<Rung> out = new ArrayList<>();
        for (String one : text == null ? new String[0] : text.split(";")) {
            String[] f = one.split(",", 3);
            if (f.length == 3) {
                out.add(new Rung(UUID.fromString(f[0]), f[2], Integer.parseInt(f[1])));
            }
        }
        return out;
    }
}
