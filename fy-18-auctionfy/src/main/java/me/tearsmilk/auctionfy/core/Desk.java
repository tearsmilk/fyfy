package me.tearsmilk.auctionfy.core;

import me.tearsmilk.auctionfy.core.Db.Trouble;
import me.tearsmilk.auctionfy.core.Store.Answer;
import me.tearsmilk.auctionfy.core.Store.Box;
import me.tearsmilk.auctionfy.core.Store.Given;
import me.tearsmilk.auctionfy.core.Store.Kind;
import me.tearsmilk.auctionfy.core.Store.Move;
import me.tearsmilk.auctionfy.core.Store.News;
import me.tearsmilk.auctionfy.core.Store.No;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What players do with the auction: the steps between the inventories, the coins and the database, in an order in which the
 * server can die after any of them. All methods are called on the main thread; the database has a thread of its own.
 */
public final class Desk {

    /** Tells players something. Main thread; nothing happens when he is not here. */
    public interface Voice {
        /** @param lot what it is about, may be null */
        void say(UUID who, String path, Lot lot, int amount, String... values);

        /** @param joined it happened while he was away */
        void news(UUID who, List<News> news, boolean joined);

        /** He has bought or won it, and nothing can change that. It may be said more than once for one thing. */
        void owner(UUID who, String name, byte[] item);

        /** Something in the auction is different. */
        void changed();
    }

    /**
     * @param tax percent
     * @param most the highest bid
     * @param offline whether players who are away get their coins at once
     */
    public record Options(double tax, long most, boolean offline, int historyDays) {}

    /** What he wants to put up. @param seconds how long @param keep seconds in his box after that */
    public record Draft(boolean bids, boolean full, long price, long step, long seconds, long keep, int limit) {}

    private interface Ask<T> {
        T run() throws Trouble;
    }

    private static final long PAUSE = 60_000;

    private final Store store;
    private final Purse purse;
    private final Hands hands;
    private final Stones stones;
    private final Voice voice;
    private final Executor main;
    private final Executor db;
    private final LongSupplier clock;
    private final Supplier<Options> options;
    private final Logger logger;
    /** Of this run of the server, and of the one before. */
    private final String token;
    private final String last;

    /** Who is in the middle of something: one thing at a time. */
    private final Set<UUID> busy = new HashSet<>();
    private final Map<Long, Lot> lots = new LinkedHashMap<>();
    private final Map<UUID, Map<Long, Box>> boxes = new HashMap<>();
    /** Boxes that did not fit into the inventory: not again before he comes the next time. */
    private final Set<Long> tried = new HashSet<>();
    private final Map<UUID, Long> refused = new HashMap<>();
    private long rev;
    private boolean paying;
    private boolean settling;
    /** {@link #settle} has to come after the payment. */
    private boolean unsettled;
    private boolean down;
    private volatile boolean polling;

    public Desk(Store store, Purse purse, Hands hands, Stones stones, Voice voice, Executor main, Executor db, LongSupplier clock, Supplier<Options> options, Logger logger, String token, String last) {
        this.store = store;
        this.purse = purse;
        this.hands = hands;
        this.stones = stones;
        this.voice = voice;
        this.main = main;
        this.db = db;
        this.clock = clock;
        this.options = options;
        this.logger = logger;
        this.token = token;
        this.last = last;
    }

    /** On the thread of the database, and what follows on the main thread. */
    private <T> void ask(Ask<T> work, Consumer<T> then, Runnable failed) {
        db.execute(() -> {
            try {
                T out = work.run();
                main.execute(() -> {
                    up();
                    try {
                        then.accept(out);
                    } catch (RuntimeException e) { // a mistake, here or in another plugin. Nobody stays busy for ever because of it
                        logger.log(Level.SEVERE, "The auction could not finish something, it tries again", e);
                        failed.run();
                    }
                });
            } catch (Trouble e) {
                main.execute(() -> {
                    down(e);
                    failed.run();
                });
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "The auction could not finish something, it tries again", e);
                main.execute(failed);
            }
        });
    }

    private void down(Trouble e) {
        if (!down) {
            down = true;
            logger.severe("The database of the auction cannot be used, nothing is sold until it works again: " + e.getMessage());
        }
    }

    private void up() {
        if (down) {
            down = false;
            logger.info("The database of the auction works again");
        }
    }

    // ---------------------------------------------------------------- what is there

    public Collection<Lot> lots() {
        return lots.values();
    }

    /** Null when it is gone. */
    public Lot lot(long id) {
        Lot l = lots.get(id);
        return l == null || l.ends() <= clock.getAsLong() ? null : l;
    }

    /** The oldest first. */
    public List<Box> box(UUID who) {
        long now = clock.getAsLong();
        return boxes.getOrDefault(who, Map.of()).values().stream().filter(b -> b.until() == 0 || b.until() > now).toList();
    }

    public boolean busy(UUID who) {
        return busy.contains(who);
    }

    public boolean works() {
        return !down && mine;
    }

    // ---------------------------------------------------------------- whether this server may

    /** The name of this server in a shared auction is its own, see {@link Store#mine}. */
    private boolean mine;
    private boolean asking;
    private boolean told;
    private long signed;

    private void sign(long now) {
        if (asking || mine && now - signed < 5000) {
            return;
        }
        asking = true;
        ask(() -> store.mine(token, last), yes -> {
            asking = false;
            signed = now;
            if (!yes && !told) {
                logger.severe("Another server uses the same name in the shared auction. Two servers with one name would lose things and coins, so the auction stays closed on this one. "
                        + "Give every server a name of its own: config.yml, storage.server, or leave it empty and delete data/server.txt here. Then restart");
            } else if (yes && told) {
                logger.info("The name of this server is free again, the auction opens");
            }
            told = !yes;
            mine = yes;
        }, () -> asking = false);
    }

    /** Asks for what is different. */
    public void poll() {
        if (polling) {
            return; // it is on its way already and has not looked yet
        }
        polling = true;
        long[] since = {0};
        main.execute(() -> {
            since[0] = rev;
            ask(() -> {
                polling = false;
                return store.poll(since[0]);
            }, this::apply, () -> polling = false);
        });
    }

    private void apply(Store.Changes c) {
        if (c.rev() < rev) {
            return;
        }
        boolean first = rev == 0;
        rev = c.rev();
        c.goneLots().forEach(lots::remove);
        c.lots().forEach(l -> lots.put(l.id(), l));
        Set<Long> gone = new HashSet<>(c.goneBoxes());
        c.boxes().forEach(b -> gone.add(b.id())); // it may have another owner now
        if (!gone.isEmpty()) {
            boxes.values().forEach(m -> m.keySet().removeAll(gone));
            boxes.values().removeIf(Map::isEmpty);
        }
        c.boxes().forEach(b -> boxes.computeIfAbsent(b.owner(), k -> new TreeMap<>()).put(b.id(), b));
        if (!first && (!c.lots().isEmpty() || !gone.isEmpty() || !c.goneLots().isEmpty())) {
            voice.changed();
        }
        Set<UUID> news = new HashSet<>();
        for (News n : c.news()) {
            if (hands.session(n.who()) != null && news.add(n.who())) {
                if (busy.contains(n.who())) {
                    untold.add(n.who()); // when he is done
                } else {
                    tell(n.who(), false);
                }
            }
        }
        for (Box b : c.boxes()) {
            if (b.kind() != Kind.EXPIRED && !b.pebble()) {
                voice.owner(b.owner(), b.ownerName(), b.item());
            }
            fetch(b.owner());
        }
    }

    /** News came while they were in the middle of something. */
    private final Set<UUID> untold = new HashSet<>();

    private void tell(UUID who, boolean joined) {
        untold.remove(who);
        ask(() -> store.tell(who), news -> {
            if (!news.isEmpty()) {
                voice.news(who, news, joined);
            }
        }, () -> { });
    }

    // ---------------------------------------------------------------- coming

    /** He is here: what his file does not know after a crash is made good. Until then he cannot use the auction. */
    public void enter(UUID who) {
        busy.add(who);
        Object session = hands.session(who);
        if (session == null) {
            busy.remove(who);
            return;
        }
        if (!mine) {
            late.put(who, 0L);
            return;
        }
        long number = hands.number(who);
        long file = files.computeIfAbsent(who, k -> number); // what he has got since he came is not on the disk yet
        ask(() -> store.joined(who, file, number), moves -> {
            if (hands.session(who) == session) {
                catchUp(who, moves);
            } else if (hands.session(who) == null) {
                busy.remove(who);
            }
        }, () -> later(who, session));
    }

    /** The number each of them had when he came. */
    private final Map<UUID, Long> files = new HashMap<>();
    /** Those who have to be asked again, because the database did not answer. */
    private final Map<UUID, Long> late = new HashMap<>();

    private void catchUp(UUID who, List<Move> moves) {
        Hands.Limbo left = hands.limbo(who);
        if (left != null && moves.stream().noneMatch(m -> m.nonce().equals(left.nonce()))) {
            // the auction never got it. First of all: he may have put it up once more after that, and died with the server again
            hands.clearLimbo(who);
            hands.add(who, left.item(), left.amount());
        }
        for (Move m : moves) {
            Hands.Limbo limbo = hands.limbo(who);
            if (m.given()) {
                if (!hands.fits(who, m.item(), m.amount())) {
                    ask(() -> {
                        store.undeliver(m.id(), who, name(who));
                        return null;
                    }, x -> enter(who), () -> later(who, hands.session(who)));
                    return;
                }
                hands.add(who, m.item(), m.amount());
                if (!m.nonce().startsWith(Kind.EXPIRED.name())) {
                    voice.owner(who, name(who), m.item());
                }
            } else if (limbo != null && limbo.nonce().equals(m.nonce())) {
                hands.clearLimbo(who);
            } else {
                int had = hands.remove(who, m.item(), m.amount());
                if (had < m.amount()) {
                    logger.warning("After a crash " + name(who) + " (" + who + ") should not have " + m.amount() + " things any more that lie in the auction, but only " + had + " of them were found");
                }
            }
            hands.number(who, m.id());
        }
        busy.remove(who);
        tell(who, true);
        fetch(who);
        payDue();
    }

    private final Map<UUID, String> names = new HashMap<>();

    /** Has to be known before anything else is asked for him. */
    public void name(UUID who, String name) {
        names.put(who, name);
    }

    private String name(UUID who) {
        return names.getOrDefault(who, "?");
    }

    /** He goes. What is on its way is made good when he comes again. */
    public void leave(UUID who) {
        files.remove(who);
        untold.remove(who);
        if (late.remove(who) != null) {
            busy.remove(who);
        }
        boxes.getOrDefault(who, Map.of()).keySet().forEach(tried::remove);
    }

    /** His file was just written with everything he has now: nothing up to here has to be made good after a crash. */
    public void saved(UUID who) {
        if (hands.session(who) == null || !files.containsKey(who)) {
            return;
        }
        long number = hands.number(who);
        if (files.put(who, number) != number) {
            ask(() -> {
                store.saved(who, number);
                return null;
            }, x -> { }, () -> { });
        }
    }

    /** @return false when he is in the middle of something, and he is told so */
    private boolean start(UUID who) {
        if (down || !mine) {
            voice.say(who, "down", null, 0);
            return false;
        }
        if (!busy.add(who)) {
            voice.say(who, "busy", null, 0);
            return false;
        }
        return true;
    }

    private void stop(UUID who, Object session) {
        Object now = hands.session(who);
        if (now == null || now == session) { // else he has come again meanwhile, and that has its own
            busy.remove(who);
            if (now != null && untold.contains(who)) {
                tell(who, false);
            }
            fetch(who);
        }
        poll();
    }

    /** He is asked for again in a moment, and stays busy until then. */
    private void later(UUID who, Object session) {
        Object now = hands.session(who);
        if (now == null) {
            busy.remove(who);
        } else if (now == session) {
            late.put(who, clock.getAsLong() + 3000);
        }
    }

    // ---------------------------------------------------------------- things into the inventory

    /** It is his; it only has to get there. */
    private void deliver(UUID who, Object session, Given given, Runnable then) {
        if (given == null) {
            then.run();
        } else if (given.pebbles() != null) {
            hand(given.pebbles(), then);
        } else if (given.move() == null) {
            voice.say(who, "in-box", null, 0);
            then.run();
        } else {
            Move m = given.move();
            Object now = hands.session(who);
            if (now != null && now != session) { // he has left and come again: enter() finds it
                then.run();
            } else if (now != null && hands.fits(who, m.item(), m.amount())) {
                hands.add(who, m.item(), m.amount());
                hands.number(who, m.id());
                then.run();
            } else {
                ask(() -> {
                    store.undeliver(m.id(), who, name(who));
                    return null;
                }, x -> {
                    voice.say(who, "in-box", null, 0);
                    then.run();
                }, () -> later(who, session));
            }
        }
    }

    /** Pebbles go straight from Systematic to the player. */
    private void hand(Box b, Runnable then) {
        if (stones.ready() && stones.deliver("auction:box-" + b.id(), b.owner(), b.ownerName(), b.amount())) {
            ask(() -> {
                store.delivered(b.id());
                return null;
            }, x -> then.run(), then);
        } else {
            then.run(); // settle() tries again
        }
    }

    /** What he has bought or won and did not get yet comes by itself when there is room. */
    private void fetch(UUID who) {
        if (hands.session(who) == null || busy.contains(who) || down || !mine) {
            return;
        }
        for (Box b : box(who)) {
            if (b.kind() != Kind.EXPIRED && !b.pebble() && !tried.contains(b.id())) {
                tried.add(b.id());
                if (hands.fits(who, b.item(), b.amount())) {
                    take(who, b.id(), true);
                    return;
                }
                voice.say(who, "waits-in-box", null, 0);
            }
        }
    }

    /** Says why not, when there is no room for it, or this server cannot read it. */
    private boolean hasRoom(UUID who, boolean pebble, byte[] item, int amount) {
        boolean yes = room(who, pebble, item, amount);
        if (!yes) {
            voice.say(who, pebble || hands.readable(item) ? "no-room" : "unreadable", null, 0);
        }
        return yes;
    }

    private boolean room(UUID who, boolean pebble, byte[] item, int amount) {
        return pebble ? stones.ready() && stones.room(who) >= amount : hands.fits(who, item, amount);
    }

    /** Out of the box. */
    public void take(UUID who, long box, boolean quiet) {
        Box b = boxes.getOrDefault(who, Map.of()).get(box);
        if (b == null) {
            voice.say(who, "gone", null, 0);
        } else if (hasRoom(who, b.pebble(), b.item(), b.amount()) && start(who)) {
            Object session = hands.session(who);
            ask(() -> store.takeBox(box, who, clock.getAsLong()), a -> {
                if (a.no() != null) {
                    voice.say(who, "gone", null, 0);
                    stop(who, session);
                } else {
                    deliver(who, session, a.value(), () -> {
                        voice.say(who, quiet ? "came" : "taken", null, 0);
                        stop(who, session);
                    });
                }
            }, () -> unsure(who, session));
        }
    }

    /** The database did not answer: whether it has happened is found out like after a crash. */
    private void unsure(UUID who, Object session) {
        voice.say(who, "down", null, 0);
        later(who, session);
    }

    // ---------------------------------------------------------------- selling

    /** Lots whose pebbles are in the store for sure, but the database did not hear of it yet. Systematic forgets old answers. */
    private final Set<Long> kept = new HashSet<>();

    /** What is in his hand. Everything about it was checked. @param pebbles how many, 0 = it is something else */
    public void sell(UUID who, Draft d, int pebbles) {
        if (!start(who)) {
            return;
        }
        Object session = hands.session(who);
        long now = clock.getAsLong();
        long hold = pebbles > 0 ? stones.ready() ? stones.hold(who, pebbles) : 0 : 0;
        if (pebbles > 0 && hold == 0) {
            voice.say(who, "pebbles-off", null, 0);
            stop(who, session);
            return;
        }
        String nonce = UUID.randomUUID().toString();
        Hands.Limbo thing = pebbles > 0 ? new Hands.Limbo("", new byte[0], pebbles) : hands.toLimbo(who, nonce);
        Lot l = new Lot(0, d.bids(), "", pebbles > 0, who, name(who), thing.item(), thing.amount(), d.full() || d.bids(), d.price(), d.step(), List.of(), now, now + d.seconds() * 1000, d.keep());
        ask(() -> store.put(l, nonce, hold, d.limit()), a -> {
            if (a.no() != null) {
                back(who, session, hold);
                voice.say(who, "limit", null, 0, "n", String.valueOf(d.limit()));
                stop(who, session);
            } else if (pebbles > 0) {
                boolean stored = stones.store(hold);
                if (stored) {
                    kept.add(a.value().lot().id());
                } else {
                    stones.release(hold);
                }
                ask(() -> {
                    store.activate(a.value().lot().id(), stored);
                    return null;
                }, x -> {
                    kept.remove(a.value().lot().id());
                    voice.say(who, stored ? "put" : "pebbles-off", a.value().lot(), thing.amount());
                    stop(who, session);
                }, () -> stop(who, session));
            } else {
                if (hands.session(who) == session) {
                    hands.clearLimbo(who);
                    hands.number(who, a.value().out().id());
                }
                voice.say(who, "put", a.value().lot(), thing.amount());
                stop(who, session);
            }
        }, () -> {
            if (hold != 0) {
                stones.release(hold); // a lot that is there after all waits, and is dropped because of this
                voice.say(who, "down", null, 0);
                stop(who, session);
            } else {
                unsure(who, session);
            }
        });
    }

    private void back(UUID who, Object session, long hold) {
        if (hold != 0) {
            stones.release(hold);
        } else if (hands.session(who) == session) {
            Hands.Limbo l = hands.limbo(who);
            hands.clearLimbo(who);
            hands.add(who, l.item(), l.amount());
        }
    }

    /** His lot comes back to him. */
    public void off(UUID who, long lot) {
        Lot l = lot(lot);
        if (l == null) {
            voice.say(who, "gone", null, 0);
        } else if (!l.ladder().isEmpty()) {
            voice.say(who, "has-bids", null, 0);
        } else if (hasRoom(who, l.pebble(), l.item(), l.amount()) && start(who)) {
            Object session = hands.session(who);
            ask(() -> store.takeOff(lot, who, true, clock.getAsLong()), a -> {
                if (a.no() != null) {
                    voice.say(who, a.no() == No.HAS_BIDS ? "has-bids" : "gone", null, 0);
                    stop(who, session);
                } else {
                    deliver(who, session, a.value(), () -> {
                        voice.say(who, "withdrawn", l, l.amount());
                        stop(who, session);
                    });
                }
            }, () -> unsure(who, session));
        }
    }

    // ---------------------------------------------------------------- buying

    private void refuse(UUID who, No no) {
        voice.say(who, switch (no) {
            case GONE -> "gone";
            case OWN -> "own";
            case ONLY_WHOLE -> "only-whole";
            case TOO_MUCH -> "too-much";
            default -> "changed";
        }, null, 0);
    }

    /** @param coins what he has seen it costs */
    public void buy(UUID who, long lot, int n, long coins) {
        Lot l = lot(lot);
        No no = l == null || l.bids() ? No.GONE : l.seller().equals(who) ? No.OWN : n < 1 || n > l.amount() || l.cost(n) != coins ? No.CHANGED : n < l.amount() && l.full() ? No.ONLY_WHOLE : null;
        if (no != null) {
            refuse(who, no);
        } else if (hasRoom(who, l.pebble(), l.item(), n) && canPay(who, coins) && start(who)) {
            Object session = hands.session(who);
            ask(() -> store.reserve(lot, who, name(who), n, coins, clock.getAsLong()), a -> {
                if (a.no() != null) {
                    refuse(who, a.no());
                    stop(who, session);
                    return;
                }
                String key = "deal-" + a.value().id();
                Purse.Result paid = hands.session(who) == session ? purse.take(key, who, coins) : Purse.Result.FAILED;
                long now = clock.getAsLong();
                if (paid == Purse.Result.DONE) {
                    boolean direct = room(who, l.pebble(), l.item(), n);
                    ask(() -> store.finish(a.value().id(), Store.afterTax(coins, options.get().tax()), direct, now), given -> {
                        purse.end(key);
                        if (given != null && given.pebbles() == null) {
                            voice.owner(who, name(who), l.item());
                        }
                        voice.say(who, "bought", l, n, "sum", String.valueOf(coins), "player", l.sellerName());
                        deliver(who, session, given, () -> stop(who, session));
                    }, () -> unsure(who, session));
                } else {
                    ask(() -> {
                        store.cancel(a.value().id(), now);
                        return null;
                    }, x -> {
                        purse.end(key);
                        voice.say(who, paid == Purse.Result.NOT_ENOUGH ? "not-enough" : paid == Purse.Result.NO_BANK ? "no-bank" : "failed", null, 0);
                        stop(who, session);
                    }, () -> unsure(who, session));
                }
            }, () -> unsure(who, session));
        }
    }

    private boolean canPay(UUID who, long coins) {
        double has = purse.balance(who);
        if (Double.isNaN(has) || has < coins) {
            voice.say(who, Double.isNaN(has) ? "no-bank" : "not-enough", null, 0);
            return false;
        }
        return true;
    }

    /** @param free the first free cell he has seen */
    public void bid(UUID who, long lot, int cell, int free) {
        Lot l = lot(lot);
        No no = l == null || !l.bids() ? No.GONE : l.seller().equals(who) ? No.OWN : l.free() != free || cell < free ? No.CHANGED : l.sum(cell) > options.get().most() ? No.TOO_MUCH : null;
        if (no != null) {
            refuse(who, no);
            return;
        }
        long sum = l.sum(cell);
        long pay = l.price(who, cell);
        if (!canPay(who, pay) || !start(who)) {
            return;
        }
        Object session = hands.session(who);
        String key = "bid-" + UUID.randomUUID();
        Purse.Result paid = purse.take(key, who, pay);
        if (paid != Purse.Result.DONE) {
            purse.end(key);
            voice.say(who, paid == Purse.Result.NOT_ENOUGH ? "not-enough" : paid == Purse.Result.NO_BANK ? "no-bank" : "failed", null, 0);
            stop(who, session);
            return;
        }
        ask(() -> store.bid(key, new Store.Bid(lot, cell, free, sum, pay), who, name(who), options.get().most(), clock.getAsLong()), a -> {
            purse.end(key);
            if (a.no() != null) {
                refuse(who, a.no());
            } else {
                voice.say(who, "bid", a.value(), a.value().amount(), "sum", String.valueOf(sum));
            }
            payDue();
            stop(who, session);
        }, () -> { // settle() finds out
            voice.say(who, "down", null, 0);
            stop(who, session);
        });
    }

    // ---------------------------------------------------------------- again and again

    /** Every few seconds: time, coins, and what was left open. */
    public void tick() {
        long now = clock.getAsLong();
        sign(now);
        if (!mine) {
            poll();
            return;
        }
        for (Map.Entry<UUID, Long> e : new HashMap<>(late).entrySet()) {
            if (e.getValue() <= now) {
                late.remove(e.getKey());
                enter(e.getKey());
            }
        }
        double tax = options.get().tax();
        ask(() -> store.expire(now, tax), n -> { }, () -> { });
        payDue();
        settle();
        poll();
    }

    /** Coins people have to get: here, or for everybody when this is the only server. */
    public void payDue() {
        if (paying || down || !mine) {
            return;
        }
        long now = clock.getAsLong();
        refused.values().removeIf(t -> now - t > PAUSE);
        List<UUID> who = options.get().offline() ? null : names.keySet().stream().filter(u -> hands.session(u) != null && !refused.containsKey(u)).toList();
        if (who != null && who.isEmpty() || !purse.here()) {
            return;
        }
        paying = true;
        ask(() -> store.claim(who, List.copyOf(refused.keySet())), all -> {
            if (all.isEmpty()) {
                paid();
                return;
            }
            Map<Long, Boolean> done = new LinkedHashMap<>();
            for (Store.Due d : all) {
                Purse.Result r = purse.give("due-" + d.id(), d.who(), d.coins());
                if (r != Purse.Result.DONE) {
                    refused.put(d.who(), now);
                }
                if (purse.state("due-" + d.id()) != Purse.State.OPEN) {
                    done.put(d.id(), r == Purse.Result.DONE);
                }
            }
            ask(() -> {
                store.paid(done);
                return null;
            }, x -> {
                done.keySet().forEach(id -> purse.end("due-" + id));
                paid();
            }, this::paid);
        }, this::paid);
    }

    private void paid() {
        paying = false;
        if (unsettled) {
            settle();
        }
    }

    private record Left(List<Store.Deal> deals, List<Store.Due> claimed, List<Store.Wait> waiting, List<Box> delivering, List<Box> discarding) {}

    /** Finishes what a crash or a database that was away has left in the middle. */
    public void settle() {
        if (!mine) {
            return;
        }
        unsettled = settling || paying; // the claims of a payment that is just made are no leftovers
        if (unsettled) {
            return;
        }
        settling = true;
        purse.recover();
        ask(() -> new Left(store.deals(), store.claimed(), store.waiting(), store.delivering(), store.discarding()), this::settle, () -> settling = false);
    }

    private void settle(Left left) {
        long now = clock.getAsLong();
        List<Ask<Object>> work = new ArrayList<>();
        List<String> ends = new ArrayList<>();
        for (Store.Deal d : left.deals) {
            String key = "deal-" + d.id();
            Purse.State s = purse.state(key);
            if (busy.contains(d.buyer()) && !late.containsKey(d.buyer()) || s == Purse.State.OPEN) {
                continue;
            }
            ends.add(key);
            work.add(() -> {
                if (s == Purse.State.YES) {
                    store.finish(d.id(), Store.afterTax(d.coins(), options.get().tax()), false, now);
                } else {
                    store.cancel(d.id(), now);
                }
                return null;
            });
        }
        if (!paying) {
            Map<Long, Boolean> paid = new LinkedHashMap<>();
            for (Store.Due d : left.claimed) {
                Purse.State s = purse.state("due-" + d.id());
                if (s != Purse.State.OPEN) {
                    paid.put(d.id(), s == Purse.State.YES);
                    ends.add("due-" + d.id());
                }
            }
            if (!paid.isEmpty()) {
                work.add(() -> {
                    store.paid(paid);
                    return null;
                });
            }
        }
        for (Purse.Left p : purse.left()) {
            if (p.key().startsWith("bid-") && !busy.contains(p.who()) && p.state() != Purse.State.OPEN) {
                ends.add(p.key());
                if (p.state() == Purse.State.YES) {
                    work.add(() -> {
                        store.giveBack(p.key(), p.who(), p.coins()); // nothing when the bid is there
                        return null;
                    });
                }
            }
        }
        for (Purse.Left p : purse.left()) { // the last line about it was lost
            boolean buy = p.key().startsWith("deal-");
            if (p.state() != Purse.State.OPEN && !ends.contains(p.key()) && !busy.contains(p.who()) && (buy || !paying && p.key().startsWith("due-"))
                    && (buy ? left.deals.stream().map(d -> "deal-" + d.id()) : left.claimed.stream().map(d -> "due-" + d.id())).noneMatch(p.key()::equals)) {
                ends.add(p.key());
            }
        }
        if (stones.ready()) {
            for (Store.Wait w : left.waiting) {
                if (!busy.contains(w.seller())) { // else he is just putting it up
                    boolean yes = kept.contains(w.lot()) || stones.confirmed(w.hold());
                    if (!yes) {
                        stones.release(w.hold());
                    }
                    work.add(() -> {
                        store.activate(w.lot(), yes);
                        main.execute(() -> kept.remove(w.lot()));
                        return null;
                    });
                }
            }
            for (Box b : left.delivering) {
                if (stones.deliver("auction:box-" + b.id(), b.owner(), b.ownerName(), b.amount())) {
                    work.add(() -> {
                        store.delivered(b.id());
                        return null;
                    });
                }
            }
            for (Box b : left.discarding) {
                if (stones.discard("auction:gone-" + b.id(), b.amount())) {
                    work.add(() -> {
                        store.delivered(b.id());
                        return null;
                    });
                }
            }
        }
        if (work.isEmpty()) {
            ends.forEach(purse::end);
            settling = false;
            return;
        }
        ask(() -> {
            for (Ask<Object> w : work) {
                w.run();
            }
            return null;
        }, x -> {
            ends.forEach(purse::end);
            settling = false;
            poll();
        }, () -> settling = false);
    }

    // ---------------------------------------------------------------- the rest

    public void history(UUID who, int most, Consumer<List<News>> then) {
        ask(() -> store.history(who, most), then, () -> voice.say(who, "down", null, 0));
    }

    public void sound(UUID who, boolean on) {
        ask(() -> {
            store.sound(who, on);
            return null;
        }, x -> { }, () -> { });
    }

    /** By an admin. */
    public void remove(long lot, Consumer<Lot> then) {
        ask(() -> store.remove(lot, clock.getAsLong()), a -> {
            then.accept(a.value());
            poll();
        }, () -> then.accept(null));
    }

    /** Whether nothing is open any more. For a normal stop. */
    public boolean idle() {
        return mine && !down && !paying && !settling && late.isEmpty() && purse.left().isEmpty() && kept.isEmpty();
    }

    /** Rows nobody needs any more. */
    public void clean() {
        int days = Math.max(1, options.get().historyDays());
        ask(() -> {
            store.clean(clock.getAsLong(), days);
            return null;
        }, x -> { }, () -> { });
    }
}
