package me.tearsmilk.auctionfy.core;

import me.tearsmilk.auctionfy.core.Db.Trouble;
import me.tearsmilk.auctionfy.core.Db.Tx;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything of the auction that lasts. Every method is one transaction. Not on the main thread. No Bukkit.
 *
 * <p>Things that leave or enter an inventory have a number, and the player carries the number of the last one that is in his
 * file. After a crash {@link #joined} tells what his file does not know yet. Coins lie with another plugin, see {@link Purse}.
 */
public final class Store {

    /** Why something did not work. */
    public enum No {
        /** Sold, expired, or taken off. */
        GONE,
        /** It costs something else now, or somebody has bid meanwhile. */
        CHANGED,
        OWN, LIMIT, ONLY_WHOLE, HAS_BIDS, TOO_MUCH
    }

    /** @param no null when it worked */
    public record Answer<T>(T value, No no) {
        static <T> Answer<T> yes(T value) {
            return new Answer<>(value, null);
        }

        static <T> Answer<T> no(No why) {
            return new Answer<>(null, why);
        }
    }

    public enum Kind { EXPIRED, BOUGHT, WON }

    /** Something that waits for its owner. @param until when it is gone, 0 = never: what is paid does not vanish */
    public record Box(long id, String server, boolean pebble, UUID owner, String ownerName, byte[] item, int amount, Kind kind, long until) {}

    /** A purchase that is not paid yet. The pieces are out of the lot. */
    public record Deal(long id, long lot, UUID buyer, String buyerName, int amount, long coins) {}

    /** Coins somebody has to get. */
    public record Due(long id, UUID who, long coins) {}

    public enum Note { SOLD, OUTBID, WON, EXPIRED }

    /** What somebody has to know. @param other the other player, or "" */
    public record News(long id, UUID who, Note kind, byte[] item, int amount, long coins, String other, long time) {}

    /** Things on their way into (given) or out of an inventory. @param nonce of what he has put up; of what he gets KIND:UNTIL of the box it would be in */
    public record Move(long id, boolean given, byte[] item, int amount, String nonce) {}

    /** What he gets: a move into his inventory, or the pebbles of a box that Systematic delivers. The other one is null. */
    public record Given(Move move, Box pebbles) {}

    /** What is different since the number that was asked for. */
    public record Changes(long rev, List<Lot> lots, List<Long> goneLots, List<Box> boxes, List<Long> goneBoxes, List<News> news) {}

    private static final int WAITING = 0;
    private static final int ACTIVE = 1;
    private static final int GONE = 2;
    private static final int DELIVERING = 3;
    /** Pebbles nobody has fetched in time: they have to leave the store of the auction. */
    private static final int DISCARDING = 4;
    /** Nobody has fetched it in time. */
    private static final int LAPSED = 5;
    private static final long DAY = 24 * 3600_000L;
    private static final byte[] NOTHING = new byte[0];

    private final Db db;
    private final String server;

    public Store(Db db, String server) {
        this.db = db;
        this.server = server;
    }

    // ---------------------------------------------------------------- which server this is

    /** After so long without a sign a server is not there any more. */
    private static final long LOST = 30_000;

    /**
     * Two servers with one name would take what the other one is just doing for leftovers of a crash. So a name belongs to one
     * running server. This is its sign of life as well.
     *
     * @param token of this run
     * @param last  of the run before on this server, or ""
     * @return false when another one has the name
     */
    public boolean mine(String token, String last) throws Trouble {
        return db.lite() || db.change(key("mine"), tx -> {
            long now = tx.one("SELECT CAST(UNIX_TIMESTAMP(NOW(3)) * 1000 AS SIGNED)", r -> r.getLong(1)); // the clocks of the servers may differ
            String has = tx.one("SELECT token FROM {p}servers WHERE name = ? AND seen > ?{lock}", r -> r.getString(1), server, now - LOST);
            if (has != null && !has.equals(token) && !has.equals(last)) {
                return false;
            }
            tx.update("DELETE FROM {p}servers WHERE name = ?", server);
            tx.update("INSERT INTO {p}servers (name, token, seen) VALUES (?, ?, ?)", server, token, now);
            return true;
        });
    }

    /** Everything was finished and all files of players are written: the numbers in them are not needed any more. @param yes false while the server runs */
    public void clean(boolean yes, String token) throws Trouble {
        db.change(key("clean"), tx -> {
            tx.update("DELETE FROM {p}servers WHERE name = ? AND token = ?", server, yes ? token : "");
            return tx.update("UPDATE {p}meta SET v = ? WHERE k = 'clean'", yes);
        });
    }

    private static final String[][] COPY = {
        {"lots", "id, rev, state, bids, server, pebble, hold, seller, seller_name, item, amount, whole, price, step, ladder, created, ends, keep", "state = 1"},
        {"box", "id, rev, state, server, pebble, owner, owner_name, item, amount, kind, until", "state = 1"},
        {"due", "id, who, coins, claimed", "1 = 1"},
        {"notes", "id, rev, who, kind, item, amount, coins, other, time, seen", "1 = 1"},
        {"prefs", "who, sound", "1 = 1"}
    };

    /**
     * Everything of a server that had the auction for itself goes into the shared one. Once, however often it is called.
     *
     * @return how many lots and boxes; -1 when the old one was not finished with everything, -2 when it has come already
     */
    public int adopt(Db old) throws Trouble {
        long[] first = old.look(tx -> new long[] {tx.one("SELECT v FROM {p}meta WHERE k = 'clean'", r -> r.getLong(1)), tx.one("SELECT v FROM {p}meta WHERE k = 'id'", r -> r.getLong(1)),
            tx.one("SELECT COUNT(*) FROM {p}deals", r -> r.getLong(1)) + tx.one("SELECT COUNT(*) FROM {p}due WHERE claimed <> ''", r -> r.getLong(1))
                + tx.one("SELECT COUNT(*) FROM {p}lots WHERE state = " + WAITING, r -> r.getLong(1)) + tx.one("SELECT COUNT(*) FROM {p}box WHERE state IN (" + DELIVERING + ", " + DISCARDING + ")", r -> r.getLong(1)),
            tx.one("SELECT v FROM {p}meta WHERE k = 'rev'", r -> r.getLong(1))});
        String key = "adopt-" + server + "-" + first[1] + "-" + first[3];
        if (db.done(key)) {
            return -2;
        }
        if (first[0] != 1 || first[2] > 0) {
            return -1;
        }
        Map<String, List<Object[]>> rows = new java.util.LinkedHashMap<>();
        for (String[] t : COPY) {
            int n = t[1].split(",").length;
            rows.put(t[0], old.look(tx -> tx.all("SELECT " + t[1] + " FROM {p}" + t[0] + " WHERE " + t[2], r -> {
                Object[] row = new Object[n];
                for (int i = 0; i < n; i++) {
                    row[i] = r.getObject(i + 1);
                }
                return row;
            })));
        }
        return db.change(key, tx -> {
            tx.update("UPDATE {p}meta SET v = ? WHERE k = 'id' AND v < ?", first[1], first[1]);
            int n = 0;
            for (String[] t : COPY) {
                List<String> columns = List.of(t[1].split(", "));
                for (Object[] row : rows.get(t[0])) {
                    if (columns.contains("id")) {
                        row[0] = tx.next(); // both may have the same numbers
                    }
                    if (columns.contains("rev")) {
                        row[1] = tx.rev;
                    }
                    if (columns.contains("server")) {
                        row[columns.indexOf("server")] = server;
                    }
                    if (t[0].equals("prefs") && tx.one("SELECT 1 FROM {p}prefs WHERE who = ?", r -> true, row[0]) != null) {
                        continue;
                    }
                    tx.update("INSERT INTO {p}" + t[0] + " (" + t[1] + ") VALUES (?" + ", ?".repeat(row.length - 1) + ")", row);
                    n += columns.contains("server") ? 1 : 0;
                }
            }
            return n;
        });
    }

    private static String key(String what) {
        return what + "-" + UUID.randomUUID();
    }

    // ---------------------------------------------------------------- rows

    private static final String LOT = "SELECT id, bids, server, pebble, seller, seller_name, item, amount, whole, price, step, ladder, created, ends, keep, state FROM {p}lots ";
    private static final String BOX = "SELECT id, server, pebble, owner, owner_name, item, amount, kind, until, state FROM {p}box ";

    private static UUID id(ResultSet r, int column) throws SQLException {
        return UUID.fromString(r.getString(column));
    }

    private static Lot lot(ResultSet r) throws SQLException {
        return new Lot(r.getLong(1), r.getInt(2) == 1, r.getString(3), r.getInt(4) == 1, id(r, 5), r.getString(6), r.getBytes(7), r.getInt(8), r.getInt(9) == 1, r.getLong(10), r.getLong(11),
                Lot.read(r.getString(12)), r.getLong(13), r.getLong(14), r.getLong(15));
    }

    private static Box box(ResultSet r) throws SQLException {
        return new Box(r.getLong(1), r.getString(2), r.getInt(3) == 1, id(r, 4), r.getString(5), r.getBytes(6), r.getInt(7), Kind.values()[r.getInt(8)], r.getLong(9));
    }

    private static Move move(ResultSet r) throws SQLException {
        return new Move(r.getLong(1), r.getInt(2) == 1, r.getBytes(3), r.getInt(4), r.getString(5));
    }

    private static Deal deal(ResultSet r) throws SQLException {
        return new Deal(r.getLong(1), r.getLong(2), id(r, 3), r.getString(4), r.getInt(5), r.getLong(6));
    }

    private static final String DEAL = "SELECT id, lot, buyer, buyer_name, amount, coins FROM {p}deals ";

    /** One that is on sale and can be bought here; null = gone. */
    private Lot active(Tx tx, long id, long now) throws SQLException {
        Lot l = tx.one(LOT + "WHERE id = ? AND state = " + ACTIVE + "{lock}", Store::lot, id);
        return l == null || l.ends() <= now || l.pebble() && !l.server().equals(server) ? null : l;
    }

    private static void gone(Tx tx, long lot) throws SQLException {
        tx.update("UPDATE {p}lots SET state = " + GONE + ", rev = ? WHERE id = ?", tx.rev, lot);
    }

    private Box box(Tx tx, Lot l, UUID owner, String name, int amount, Kind kind, long until, int state) throws SQLException {
        Box b = new Box(tx.next(), l.server(), l.pebble(), owner, name, l.item(), amount, kind, until);
        tx.update("INSERT INTO {p}box (id, rev, state, server, pebble, owner, owner_name, item, amount, kind, until) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", b.id, tx.rev, state, b.server, b.pebble,
                owner, name, b.item, amount, kind.ordinal(), until);
        return b;
    }

    /** When nobody wants it: until then it waits in the box of the seller. 0 = for ever. */
    private static long until(Lot l, long now) {
        return l.keep() <= 0 ? 0 : now + l.keep() * 1000;
    }

    private Move move(Tx tx, UUID who, boolean given, byte[] item, int amount, String nonce) throws SQLException {
        Move m = new Move(tx.next(), given, item, amount, nonce);
        tx.update("INSERT INTO {p}moves (id, server, who, given, item, amount, nonce) VALUES (?, ?, ?, ?, ?, ?, ?)", m.id, server, who, given, item, amount, nonce);
        return m;
    }

    private static void due(Tx tx, UUID who, long coins) throws SQLException {
        if (coins > 0) {
            tx.update("INSERT INTO {p}due (id, who, coins, claimed) VALUES (?, ?, ?, '')", tx.next(), who, coins);
        }
    }

    private static void note(Tx tx, UUID who, Note kind, byte[] item, int amount, long coins, String other, long now) throws SQLException {
        tx.update("INSERT INTO {p}notes (id, rev, who, kind, item, amount, coins, other, time, seen) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)", tx.next(), tx.rev, who, kind.ordinal(), item, amount, coins,
                other, now);
    }

    // ---------------------------------------------------------------- putting up

    /**
     * What the player has put up. His thing has left the inventory; it is in the {@code nonce} of his file until this is done.
     *
     * @param lot   its id does not count
     * @param hold  pebbles only: the number of the hold. The lot waits for {@link #activate}
     * @param limit how many he can have at once
     */
    public Answer<Put> put(Lot lot, String nonce, long hold, int limit) throws Trouble {
        return db.change(key("put"), tx -> {
            int has = tx.one("SELECT COUNT(*) FROM {p}lots WHERE seller = ? AND state < " + GONE, r -> r.getInt(1), lot.seller());
            if (has >= limit) {
                return Answer.no(No.LIMIT);
            }
            Lot l = new Lot(tx.next(), lot.bids(), server, lot.pebble(), lot.seller(), lot.sellerName(), lot.item(), lot.amount(), lot.full(), lot.price(), lot.step(), List.of(), lot.created(), lot.ends(),
                    lot.keep());
            tx.update("INSERT INTO {p}lots (id, rev, state, bids, server, pebble, hold, seller, seller_name, item, amount, whole, price, step, ladder, created, ends, keep) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '', ?, ?, ?)", l.id(), tx.rev, l.pebble() ? WAITING : ACTIVE, l.bids(), server, l.pebble(), hold, l.seller(), l.sellerName(), l.item(),
                    l.amount(), l.full(), l.price(), l.step(), l.created(), l.ends(), l.keep());
            return Answer.yes(new Put(l, l.pebble() ? null : move(tx, l.seller(), false, l.item(), l.amount(), nonce)));
        });
    }

    /** @param out null for pebbles */
    public record Put(Lot lot, Move out) {}

    /** The pebbles are in the store of the auction now, or they went back to the player. */
    public void activate(long lot, boolean yes) throws Trouble {
        db.change(key("activate"), tx -> tx.update("UPDATE {p}lots SET state = ?, rev = ? WHERE id = ? AND state = " + WAITING, yes ? ACTIVE : GONE, tx.rev, lot));
    }

    /** A lot with pebbles that waits for {@link #activate}. */
    public record Wait(long lot, long hold, UUID seller) {}

    /** Those of this server. */
    public List<Wait> waiting() throws Trouble {
        return db.look(tx -> tx.all("SELECT id, hold, seller FROM {p}lots WHERE state = " + WAITING + " AND server = ?", r -> new Wait(r.getLong(1), r.getLong(2), id(r, 3)), server));
    }

    // ---------------------------------------------------------------- buying

    /** Takes the pieces out of the lot for him. Nobody else can buy them; then he pays, then {@link #finish} or {@link #cancel}. @param coins what he has seen */
    public Answer<Deal> reserve(long lot, UUID buyer, String name, int n, long coins, long now) throws Trouble {
        return db.change(key("reserve"), tx -> {
            Lot l = active(tx, lot, now);
            if (l == null || l.bids()) {
                return Answer.no(No.GONE);
            }
            if (l.seller().equals(buyer)) {
                return Answer.no(No.OWN);
            }
            if (n < 1 || n > l.amount() || l.cost(n) != coins) {
                return Answer.no(No.CHANGED);
            }
            if (n < l.amount() && l.full()) {
                return Answer.no(No.ONLY_WHOLE);
            }
            Deal d = new Deal(tx.next(), lot, buyer, name, n, coins);
            tx.update("INSERT INTO {p}deals (id, lot, server, buyer, buyer_name, amount, coins, time) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", d.id, lot, server, buyer, name, n, coins, now);
            tx.update("UPDATE {p}lots SET amount = amount - ?, price = price - ?, state = ?, rev = ? WHERE id = ?", n, coins, n == l.amount() ? GONE : ACTIVE, tx.rev, lot);
            return Answer.yes(d);
        });
    }

    /**
     * He has paid: he gets the pieces, the seller his coins.
     *
     * @param coins  for the seller, after the tax
     * @param direct into his inventory, else into his box
     * @return null when it was finished or cancelled before; the {@link Given} is empty when it is in his box
     */
    public Given finish(long deal, long coins, boolean direct, long now) throws Trouble {
        return db.change(key("finish"), tx -> {
            Deal d = tx.one(DEAL + "WHERE id = ?{lock}", Store::deal, deal);
            if (d == null) {
                return null;
            }
            Lot l = tx.one(LOT + "WHERE id = ?", Store::lot, d.lot);
            tx.update("DELETE FROM {p}deals WHERE id = ?", deal);
            due(tx, l.seller(), coins);
            note(tx, l.seller(), Note.SOLD, l.item(), d.amount, coins, d.buyerName, now);
            return give(tx, l, d.buyer, d.buyerName, d.amount, Kind.BOUGHT, 0, direct);
        });
    }

    /** @param until as in {@link Box}, for the case that it does not get there */
    private Given give(Tx tx, Lot l, UUID who, String name, int amount, Kind kind, long until, boolean direct) throws SQLException {
        if (l.pebble()) {
            return new Given(null, box(tx, l, who, name, amount, kind, until, DELIVERING));
        }
        if (direct) {
            return new Given(move(tx, who, true, l.item(), amount, kind + ":" + until), null);
        }
        box(tx, l, who, name, amount, kind, until, ACTIVE);
        return new Given(null, null);
    }

    /** He has not paid: the pieces go back into the lot, or to the seller when its time is over. */
    public void cancel(long deal, long now) throws Trouble {
        db.change(key("cancel"), tx -> {
            Deal d = tx.one(DEAL + "WHERE id = ?{lock}", Store::deal, deal);
            if (d == null) {
                return null;
            }
            tx.update("DELETE FROM {p}deals WHERE id = ?", deal);
            Lot l = tx.one(LOT + "WHERE id = ?{lock}", Store::lot, d.lot);
            int state = tx.one("SELECT state FROM {p}lots WHERE id = ?", r -> r.getInt(1), d.lot);
            if (l.ends() > now && (state == ACTIVE || l.amount() == 0)) { // all of it was reserved, or some of it
                tx.update("UPDATE {p}lots SET amount = amount + ?, price = price + ?, state = " + ACTIVE + ", rev = ? WHERE id = ?", d.amount, d.coins, tx.rev, d.lot);
            } else {
                box(tx, l, l.seller(), l.sellerName(), d.amount, Kind.EXPIRED, until(l, now), ACTIVE);
            }
            return null;
        });
    }

    /** Purchases of this server that were neither finished nor cancelled. */
    public List<Deal> deals() throws Trouble {
        return db.look(tx -> tx.all(DEAL + "WHERE server = ?", Store::deal, server));
    }

    // ---------------------------------------------------------------- bids

    /** What a bid is about, as the player has seen it. @param cell the one he has clicked @param paid less than the sum when he raises his own bid */
    public record Bid(long lot, int cell, int free, long sum, long paid) {}

    /**
     * He has paid already. Whoever was the highest gets his coins back.
     *
     * @param key  the one of the payment: {@link #done} tells later whether this has happened
     * @param most the highest bid there can be
     */
    public Answer<Lot> bid(String key, Bid bid, UUID who, String name, long most, long now) throws Trouble {
        return db.change(key, tx -> {
            Lot l = active(tx, bid.lot, now);
            No no = l == null || !l.bids() ? No.GONE : l.seller().equals(who) ? No.OWN : l.free() != bid.free || bid.cell < bid.free || l.sum(bid.cell) != bid.sum || bid.paid != l.price(who, bid.cell) ? No.CHANGED
                    : bid.sum > most ? No.TOO_MUCH : null;
            if (no != null) { // his coins go back in the same change
                due(tx, who, bid.paid);
                return Answer.no(no);
            }
            Lot.Rung top = l.top();
            if (top != null && !top.who().equals(who)) {
                due(tx, top.who(), l.now());
                note(tx, top.who(), Note.OUTBID, l.item(), l.amount(), l.now(), name, now);
            }
            List<Lot.Rung> ladder = new ArrayList<>(l.ladder());
            ladder.add(new Lot.Rung(who, name, bid.cell));
            tx.update("UPDATE {p}lots SET ladder = ?, rev = ? WHERE id = ?", Lot.write(ladder), tx.rev, l.id());
            return Answer.yes(new Lot(l.id(), true, l.server(), false, l.seller(), l.sellerName(), l.item(), l.amount(), true, l.price(), l.step(), ladder, l.created(), l.ends(), l.keep()));
        });
    }

    /** Whether a change with this key has happened. */
    public boolean done(String key) throws Trouble {
        return db.done(key);
    }

    /** Coins that were taken for a bid the database never heard of. Once for a key. */
    public void giveBack(String key, UUID who, long coins) throws Trouble {
        if (!db.done(key)) {
            db.change(key, tx -> {
                due(tx, who, coins);
                return null;
            });
        }
    }

    // ---------------------------------------------------------------- off the auction

    /** The seller takes his lot back. @return {@link Given} is empty when it is in his box */
    public Answer<Given> takeOff(long lot, UUID who, boolean direct, long now) throws Trouble {
        return db.change(key("off"), tx -> {
            Lot l = active(tx, lot, now);
            if (l == null || !l.seller().equals(who)) {
                return Answer.no(No.GONE);
            }
            if (!l.ladder().isEmpty()) {
                return Answer.no(No.HAS_BIDS);
            }
            gone(tx, lot);
            return Answer.yes(give(tx, l, who, l.sellerName(), l.amount(), Kind.EXPIRED, until(l, now), direct));
        });
    }

    /** By an admin: it goes into the box of the seller, and a bidder gets his coins back. */
    public Answer<Lot> remove(long lot, long now) throws Trouble {
        return db.change(key("remove"), tx -> {
            Lot l = active(tx, lot, now);
            if (l == null) {
                return Answer.no(No.GONE);
            }
            gone(tx, lot);
            if (l.top() != null) {
                due(tx, l.top().who(), l.now());
            }
            box(tx, l, l.seller(), l.sellerName(), l.amount(), Kind.EXPIRED, until(l, now), ACTIVE);
            note(tx, l.seller(), Note.EXPIRED, l.item(), l.amount(), 0, "", now);
            return Answer.yes(l);
        });
    }

    /** Out of the box into his inventory. */
    public Answer<Given> takeBox(long box, UUID who, long now) throws Trouble {
        return db.change(key("box"), tx -> {
            Box b = tx.one(BOX + "WHERE id = ? AND state = " + ACTIVE + "{lock}", Store::box, box);
            if (b == null || !b.owner.equals(who) || b.until > 0 && b.until <= now || b.pebble && !b.server.equals(server)) {
                return Answer.no(No.GONE);
            }
            tx.update("UPDATE {p}box SET state = ?, rev = ? WHERE id = ?", b.pebble ? DELIVERING : GONE, tx.rev, box);
            return Answer.yes(b.pebble ? new Given(null, b) : new Given(move(tx, who, true, b.item, b.amount, b.kind + ":" + b.until), null));
        });
    }

    /** Pebbles of this server that Systematic has to deliver, or has just done. */
    public List<Box> delivering() throws Trouble {
        return db.look(tx -> tx.all(BOX + "WHERE state = " + DELIVERING + " AND server = ?", Store::box, server));
    }

    /** Pebbles of this server that have waited too long. {@link #delivered} when they are gone. */
    public List<Box> discarding() throws Trouble {
        return db.look(tx -> tx.all(BOX + "WHERE state = " + DISCARDING + " AND server = ?", Store::box, server));
    }

    /** Or discarded. */
    public void delivered(long box) throws Trouble {
        db.change(key("delivered"), tx -> tx.update("UPDATE {p}box SET state = " + GONE + ", rev = ? WHERE id = ?", tx.rev, box));
    }

    /** There was no room for it after all, or he has gone: it waits in his box, as long as it would have before. */
    public void undeliver(long move, UUID who, String name) throws Trouble {
        db.change(key("undeliver"), tx -> {
            Move m = tx.one("SELECT id, given, item, amount, nonce FROM {p}moves WHERE id = ? AND given = 1{lock}", Store::move, move);
            if (m != null) {
                tx.update("DELETE FROM {p}moves WHERE id = ?", move);
                String[] was = m.nonce.split(":");
                tx.update("INSERT INTO {p}box (id, rev, state, server, pebble, owner, owner_name, item, amount, kind, until) VALUES (?, ?, " + ACTIVE + ", ?, 0, ?, ?, ?, ?, ?, ?)", tx.next(), tx.rev, server, who,
                        name, m.item, m.amount, Kind.valueOf(was[0]).ordinal(), Long.parseLong(was[1]));
            }
            return null;
        });
    }

    /**
     * He is here again.
     *
     * @param file the number in his file on the disk: older moves are in it for sure and are forgotten
     * @param last the number he has now, it may be newer
     * @return those after it, the oldest first
     */
    public List<Move> joined(UUID who, long file, long last) throws Trouble {
        return db.change(key("joined"), tx -> {
            tx.update("DELETE FROM {p}moves WHERE server = ? AND who = ? AND id <= ?", server, who, file);
            return tx.all("SELECT id, given, item, amount, nonce FROM {p}moves WHERE server = ? AND who = ? AND id > ? ORDER BY id", Store::move, server, who, last);
        });
    }

    /** All moves up to this one are in his file on the disk. */
    public void saved(UUID who, long number) throws Trouble {
        db.change(key("saved"), tx -> tx.update("DELETE FROM {p}moves WHERE server = ? AND who = ? AND id <= ?", server, who, number));
    }

    // ---------------------------------------------------------------- time

    /** Ends what is over: a bidder wins, the rest goes into the box of the seller; what has waited there too long is gone. @param tax percent */
    public int expire(long now, double tax) throws Trouble {
        List<Long> over = db.look(tx -> tx.all("SELECT id FROM {p}lots WHERE state = " + ACTIVE + " AND ends <= ?", r -> r.getLong(1), now));
        int n = 0;
        for (long id : over) {
            n += db.change(key("end"), tx -> {
                Lot l = tx.one(LOT + "WHERE id = ? AND state = " + ACTIVE + "{lock}", Store::lot, id);
                if (l == null) {
                    return 0; // another server was faster
                }
                gone(tx, id);
                Lot.Rung top = l.top();
                if (top == null) {
                    box(tx, l, l.seller(), l.sellerName(), l.amount(), Kind.EXPIRED, until(l, now), ACTIVE);
                    note(tx, l.seller(), Note.EXPIRED, l.item(), l.amount(), 0, "", now);
                } else {
                    long coins = afterTax(l.now(), tax);
                    box(tx, l, top.who(), top.name(), l.amount(), Kind.WON, 0, ACTIVE);
                    due(tx, l.seller(), coins);
                    note(tx, l.seller(), Note.SOLD, l.item(), l.amount(), coins, top.name(), now);
                    note(tx, top.who(), Note.WON, l.item(), l.amount(), l.now(), l.sellerName(), now);
                }
                return 1;
            });
        }
        if (db.look(tx -> tx.one("SELECT 1 FROM {p}box WHERE state = " + ACTIVE + " AND until > 0 AND until <= ?", r -> true, now)) != null) {
            db.change(key("gone"), tx -> tx.update("UPDATE {p}box SET state = CASE WHEN pebble = 1 THEN " + DISCARDING + " ELSE " + LAPSED + " END, rev = ? WHERE state = " + ACTIVE
                    + " AND until > 0 AND until <= ?", tx.rev, now));
        }
        return n;
    }

    public static long afterTax(long coins, double tax) {
        return Math.max(0, coins - (long) Math.floor(coins * Math.max(0, Math.min(100, tax)) / 100));
    }

    /** Rows nobody needs any more. @param days how long the history stays */
    public void clean(long now, int days) throws Trouble {
        db.change(key("clean"), tx -> {
            tx.update("DELETE FROM {p}lots WHERE state = " + GONE + " AND ends < ? AND id NOT IN (SELECT lot FROM {p}deals)", now - 3 * DAY);
            tx.update("DELETE FROM {p}lots WHERE state = " + GONE + " AND rev < ? AND id NOT IN (SELECT lot FROM {p}deals)", tx.rev - 50_000);
            tx.update("DELETE FROM {p}box WHERE state IN (" + GONE + ", " + LAPSED + ") AND rev < ?", tx.rev - 50_000);
            tx.update("DELETE FROM {p}notes WHERE time < ? AND (seen = 1 OR time < ?)", now - days * DAY, now - 90 * DAY);
            tx.update("DELETE FROM {p}ops WHERE time < ? AND (k NOT LIKE 'bid-%' OR time < ?)", now - 14 * DAY, now - 400 * DAY); // whether a bid was made may be asked very late
            return null;
        });
    }

    // ---------------------------------------------------------------- coins

    /**
     * Marks coins as being paid by this server.
     *
     * @param who only for these, null = for everybody
     * @param not not for these
     */
    public List<Due> claim(List<UUID> who, List<UUID> not) throws Trouble {
        List<Due> open = db.look(tx -> tx.all("SELECT id, who, coins FROM {p}due WHERE claimed = ''", r -> new Due(r.getLong(1), id(r, 2), r.getLong(3))));
        List<Due> mine = open.stream().filter(d -> (who == null || who.contains(d.who)) && !not.contains(d.who)).limit(10).toList();
        if (mine.isEmpty()) {
            return mine;
        }
        return db.change(key("claim"), tx -> {
            List<Due> out = new ArrayList<>();
            for (Due d : mine) {
                if (tx.update("UPDATE {p}due SET claimed = ? WHERE id = ? AND claimed = ''", server, d.id) == 1) {
                    out.add(d);
                }
            }
            return out;
        });
    }

    /** What this server has claimed. */
    public List<Due> claimed() throws Trouble {
        return db.look(tx -> tx.all("SELECT id, who, coins FROM {p}due WHERE claimed = ?", r -> new Due(r.getLong(1), id(r, 2), r.getLong(3)), server));
    }

    /** @param paid the ones he has got; the others can be claimed again */
    public void paid(Map<Long, Boolean> paid) throws Trouble {
        db.change(key("paid"), tx -> {
            for (Map.Entry<Long, Boolean> e : paid.entrySet()) {
                tx.update(e.getValue() ? "DELETE FROM {p}due WHERE id = ?" : "UPDATE {p}due SET claimed = '' WHERE id = ?", e.getKey());
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- news

    private static News news(ResultSet r) throws SQLException {
        return new News(r.getLong(1), id(r, 2), Note.values()[r.getInt(3)], r.getBytes(4), r.getInt(5), r.getLong(6), r.getString(7), r.getLong(8));
    }

    private static final String NEWS = "SELECT id, who, kind, item, amount, coins, other, time FROM {p}notes ";

    /** Everything he has not been told yet; it counts as told with this. The oldest first. */
    public List<News> tell(UUID who) throws Trouble {
        return db.change(key("tell"), tx -> {
            List<News> out = tx.all(NEWS + "WHERE who = ? AND seen = 0 ORDER BY id", Store::news, who);
            tx.update("UPDATE {p}notes SET seen = 1 WHERE who = ? AND seen = 0", who);
            return out;
        });
    }

    /** What was bought from him, the newest first. */
    public List<News> history(UUID who, int most) throws Trouble {
        return db.look(tx -> tx.all(NEWS + "WHERE who = ? AND kind = " + Note.SOLD.ordinal() + " ORDER BY id DESC LIMIT " + most, Store::news, who));
    }

    // ---------------------------------------------------------------- for the memory of the server

    /** @param since 0 = everything that is there now */
    public Changes poll(long since) throws Trouble {
        return db.look(tx -> {
            if (since > 0 && tx.rev == since) {
                return new Changes(since, List.of(), List.of(), List.of(), List.of(), List.of());
            }
            List<Lot> lots = new ArrayList<>();
            List<Long> goneLots = new ArrayList<>();
            List<Box> boxes = new ArrayList<>();
            List<Long> goneBoxes = new ArrayList<>();
            tx.all(LOT + (since > 0 ? "WHERE rev > ?" : "WHERE rev > ? AND state = " + ACTIVE), r -> {
                Lot l = lot(r);
                return r.getInt(16) == ACTIVE ? lots.add(l) : goneLots.add(l.id());
            }, since);
            tx.all(BOX + (since > 0 ? "WHERE rev > ?" : "WHERE rev > ? AND state = " + ACTIVE), r -> {
                Box b = box(r);
                return r.getInt(10) == ACTIVE ? boxes.add(b) : goneBoxes.add(b.id);
            }, since);
            List<News> news = since == 0 ? List.of() : tx.all(NEWS + "WHERE rev > ? AND seen = 0", Store::news, since);
            return new Changes(tx.rev, lots, goneLots, boxes, goneBoxes, news);
        });
    }

    // ---------------------------------------------------------------- players

    /** Whether he does not want to hear anything. */
    public boolean silent(UUID who) throws Trouble {
        return db.look(tx -> tx.one("SELECT 1 FROM {p}prefs WHERE sound = 0 AND who = ?", r -> true, who)) != null;
    }

    public void sound(UUID who, boolean on) throws Trouble {
        db.change(key("sound"), tx -> {
            tx.update("DELETE FROM {p}prefs WHERE who = ?", who);
            return tx.update("INSERT INTO {p}prefs (who, sound) VALUES (?, ?)", who, on);
        });
    }

    /** What was his under the old id is his under the new one. @return whether there was anything */
    public boolean move(UUID from, UUID to) throws Trouble {
        return db.change(key("move"), tx -> {
            int n = 0;
            for (Lot l : tx.all(LOT + "WHERE state < " + GONE + " AND (seller = ? OR ladder LIKE ?){lock}", Store::lot, from, "%" + from + "%")) {
                List<Lot.Rung> ladder = l.ladder().stream().map(r -> r.who().equals(from) ? new Lot.Rung(to, r.name(), r.upto()) : r).toList();
                n += tx.update("UPDATE {p}lots SET seller = ?, ladder = ?, rev = ? WHERE id = ?", l.seller().equals(from) ? to : l.seller(), Lot.write(ladder), tx.rev, l.id());
            }
            n += tx.update("UPDATE {p}box SET owner = ?, rev = ? WHERE owner = ?", to, tx.rev, from);
            n += tx.update("UPDATE {p}deals SET buyer = ? WHERE buyer = ?", to, from);
            n += tx.update("UPDATE {p}due SET who = ? WHERE who = ?", to, from);
            n += tx.update("UPDATE {p}notes SET who = ? WHERE who = ?", to, from);
            n += tx.update("UPDATE {p}moves SET who = ? WHERE who = ?", to, from);
            if (tx.one("SELECT 1 FROM {p}prefs WHERE who = ?", r -> true, to) == null) {
                n += tx.update("UPDATE {p}prefs SET who = ? WHERE who = ?", to, from);
            }
            return n > 0;
        });
    }
}
