package me.tearsmilk.clanfy.core;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Supplier;

/** What players may do with clans. Every method checks everything itself, a menu may be old. Main thread. No Bukkit. */
public final class Clans {

    /** What came out of it; the texts have a line for each, see {@link #key}. */
    public enum Answer {
        DONE, NO_CLAN, HAS_CLAN, NOT_LEADER, NOT_DEPUTY, NAME_LENGTH, NAME_LETTERS, NAME_TAKEN, NO_BANK, NOT_ENOUGH, TREASURY_EMPTY, TREASURY_FULL, FEW_POINTS, MAX_LEVEL, FULL, PAID_LATER, TWO_NAMES, ALL_SLOTS,
        NOT_MEMBER, MOVE_SPOT, SAME_RANK, MANY_DEPUTIES, SELF, LEADER_LEAVES, SPOT_LOCKED, FAILED;

        public String key() {
            return "answer." + name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }
    }

    private interface Writing {
        void run() throws IOException;
    }

    private final Book book;
    private final Money money;
    private final Supplier<Rules> rules;

    public Clans(Book book, Money money, Supplier<Rules> rules) {
        this.book = book;
        this.money = money;
        this.rules = rules;
    }

    private Answer write(Writing what) {
        try {
            what.run();
            return Answer.DONE;
        } catch (IOException e) {
            money.failed(e);
            return Answer.FAILED;
        }
    }

    /** Null when he leads a clan. */
    private Answer leads(UUID who) {
        Clan c = book.of(who);
        return c == null ? Answer.NO_CLAN : c.leader().equals(who) ? null : Answer.NOT_LEADER;
    }

    /** Whether his role may do this. */
    public boolean may(UUID who, Rules.Right what) {
        Clan c = book.of(who);
        return c != null && rules.get().may(c.role(who), what);
    }

    /** Null when his role may do this. */
    private Answer allowed(UUID who, Rules.Right what) {
        return may(who, what) ? null : book.of(who) == null ? Answer.NO_CLAN : rules.get().may(Clan.Role.DEPUTY, what) ? Answer.NOT_DEPUTY : Answer.NOT_LEADER;
    }

    private static Answer of(Money.Result r) {
        return switch (r) {
            case DONE -> Answer.DONE;
            case NO_BANK -> Answer.NO_BANK;
            case NOT_ENOUGH -> Answer.NOT_ENOUGH;
            case FAILED -> Answer.FAILED;
            case LATER -> Answer.PAID_LATER;
        };
    }

    /** Whether a new clan could have this name. */
    public Answer name(String name) {
        return switch (Names.check(name, rules.get().nameLeast(), rules.get().nameMost())) {
            case LENGTH -> Answer.NAME_LENGTH;
            case LETTERS -> Answer.NAME_LETTERS;
            case FINE -> book.named(name) != null ? Answer.NAME_TAKEN : Answer.DONE;
        };
    }

    public Answer create(UUID who, String player, String name) {
        Answer a = book.of(who) != null ? Answer.HAS_CLAN : name(name);
        return a != Answer.DONE ? a : of(money.take(who, player, rules.get().price(), 0, name));
    }

    public Answer invest(UUID who, String player, long coins) {
        Clan c = book.of(who);
        return c == null ? Answer.NO_CLAN : coins < 1 ? Answer.NOT_ENOUGH : c.treasury() + coins > Book.MOST ? Answer.TREASURY_FULL : of(money.take(who, player, coins, c.id(), ""));
    }

    /** The coins are his at once, or as soon as the economy takes them. */
    public Answer withdraw(UUID who, String player, long coins) {
        Clan c = book.of(who);
        Answer no = allowed(who, Rules.Right.WITHDRAW);
        no = no != null ? no : coins < 1 || c.treasury() < coins ? Answer.TREASURY_EMPTY : !money.ready(who) ? Answer.NO_BANK : null;
        no = no != null ? no : write(() -> book.out(c.id(), who, player, coins));
        if (no == Answer.DONE) {
            money.payAll();
        }
        return no;
    }

    public Answer level(UUID who) {
        Clan c = book.of(who);
        Answer no = allowed(who, Rules.Right.SPEND);
        if (no != null) {
            return no;
        }
        Rules.Need n = rules.get().next(c.level());
        return n == null ? Answer.MAX_LEVEL : c.points() < n.points() ? Answer.FEW_POINTS : c.treasury() < n.coins() ? Answer.TREASURY_EMPTY : write(() -> book.level(c.id(), n.points(), n.coins()));
    }

    public Answer point(UUID who) {
        Clan c = book.of(who);
        Answer no = allowed(who, Rules.Right.SPEND);
        if (no != null) {
            return no;
        }
        long price = rules.get().point(c.level());
        return c.treasury() < price ? Answer.TREASURY_EMPTY : write(() -> book.points(c.id(), 1, price));
    }

    public Answer slot(UUID who) {
        Clan c = book.of(who);
        Answer no = allowed(who, Rules.Right.SPEND);
        if (no != null) {
            return no;
        }
        long price = rules.get().slotPrice();
        return c.slots() >= rules.get().extraSlots() ? Answer.ALL_SLOTS : c.treasury() < price ? Answer.TREASURY_EMPTY : write(() -> book.slot(c.id(), price));
    }

    /** Whether he can ask somebody to come. */
    public Answer canInvite(UUID who) {
        Answer no = allowed(who, Rules.Right.INVITE);
        Clan c = book.of(who);
        return no != null ? no : c.members().size() >= rules.get().places(c) ? Answer.FULL : Answer.DONE;
    }

    public Answer join(long clan, UUID who, String player) {
        Clan c = book.clan(clan);
        return c == null ? Answer.NO_CLAN : book.of(who) != null ? Answer.HAS_CLAN : c.members().size() >= rules.get().places(c) ? Answer.FULL : write(() -> book.join(clan, who, player));
    }

    public Answer kick(UUID who, UUID member) {
        Answer no = allowed(who, Rules.Right.KICK);
        Clan c = book.of(who);
        return no != null ? no : who.equals(member) ? Answer.SELF : !c.has(member) ? Answer.NOT_MEMBER : !canKick(who, member) ? Answer.SAME_RANK : write(() -> book.leave(c.id(), member, true));
    }

    /** Only somebody below him. */
    public boolean canKick(UUID who, UUID member) {
        Clan c = book.of(who);
        return may(who, Rules.Right.KICK) && c.has(member) && c.role(who).compareTo(c.role(member)) > 0;
    }

    /** Whether he can make this member a deputy. */
    public Answer canDeputy(UUID who, UUID member) {
        Answer a = canPass(who, member);
        return a == Answer.DONE && book.of(who).deputies().size() >= rules.get().deputies() ? Answer.MANY_DEPUTIES : a;
    }

    /** @param yes makes him a deputy, else a member again */
    public Answer deputy(UUID who, UUID member, boolean yes) {
        Answer a = canPass(who, member); // the same questions
        Clan c = book.of(who);
        if (a != Answer.DONE) {
            return a;
        }
        return yes && !c.deputies().contains(member) && c.deputies().size() >= rules.get().deputies() ? Answer.MANY_DEPUTIES : write(() -> book.deputy(c.id(), member, yes));
    }

    public Answer leave(UUID who) {
        Clan c = book.of(who);
        return c == null ? Answer.NO_CLAN : c.leader().equals(who) ? Answer.LEADER_LEAVES : write(() -> book.leave(c.id(), who, false));
    }

    public Answer canPass(UUID who, UUID member) {
        Answer no = leads(who);
        return no != null ? no : who.equals(member) ? Answer.SELF : member == null || !book.of(who).has(member) ? Answer.NOT_MEMBER : Answer.DONE;
    }

    public Answer pass(UUID who, UUID member) {
        Answer a = canPass(who, member);
        return a != Answer.DONE ? a : write(() -> book.leader(book.of(who).id(), member));
    }

    /** What is in the treasury goes to the leader. */
    public Answer delete(UUID who) {
        Answer no = leads(who);
        return no != null ? no : delete(book.of(who), who.toString());
    }

    /** By an admin or the leader. */
    public Answer delete(Clan c, String by) {
        Answer a = write(() -> book.delete(c.id(), by));
        if (a == Answer.DONE) {
            money.payAll();
        }
        return a;
    }

    public Answer color(UUID who, String color) {
        Answer no = leads(who);
        return no != null ? no : write(() -> book.color(book.of(who).id(), color));
    }

    public Answer friendly(UUID who) {
        Answer no = allowed(who, Rules.Right.PVP);
        return no != null ? no : write(() -> book.friendly(book.of(who).id(), !book.of(who).friendly()));
    }

    /** Seconds until this clan point can be used; 0 = now. */
    public long wait(Clan c, int n) {
        return rules.get().wait(n, book.played(c.id()));
    }

    /** One that stands can only be moved by the leader. */
    public Answer spot(UUID who, int n, Clan.Spot s) {
        Answer no = allowed(who, Rules.Right.POINTS);
        no = no == null && book.of(who).spots().containsKey(n) && leads(who) != null ? Answer.MOVE_SPOT : no;
        return no != null ? no : wait(book.of(who), n) > 0 ? Answer.SPOT_LOCKED : write(() -> book.spot(book.of(who).id(), n, s));
    }

    /** @param what points, level or treasury */
    public Answer set(Clan c, String what, long n) {
        return write(() -> book.set(c.id(), what, n));
    }
}
