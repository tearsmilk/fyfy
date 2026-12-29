package me.tearsmilk.clanfy.core;

import me.tearsmilk.clanfy.core.Clans.Answer;
import me.tearsmilk.clanfy.money.Bank;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ClansTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(1, 2);
    private static final UUID C = new UUID(1, 3);
    private static final long START = 20_000_000;

    /** The server dies in the middle of what the bank does. */
    private static final class Death extends RuntimeException {}

    private static final class Purse implements Bank {
        final Map<UUID, Double> has = new HashMap<>();
        boolean here = true;
        boolean refuses;
        /** 1 = before the money moves, 2 = after it. */
        int dies;
        /** Runs when somebody asks for a balance, and when coins have moved. */
        Runnable asked = () -> { };
        Runnable moved = () -> { };

        @Override
        public String id() {
            return "purse";
        }

        @Override
        public boolean available() {
            return here;
        }

        @Override
        public double balance(UUID player) {
            asked.run();
            return has.getOrDefault(player, 0D);
        }

        private boolean add(UUID who, double sum) {
            if (dies == 1) {
                throw new Death();
            }
            if (refuses || balance(who) + sum < 0) {
                return false;
            }
            has.merge(who, sum, Double::sum);
            if (dies == 2) {
                throw new Death();
            }
            moved.run();
            return true;
        }

        @Override
        public boolean take(UUID player, double sum) {
            return add(player, -sum);
        }

        @Override
        public boolean give(UUID player, double sum) {
            return add(player, sum);
        }

        @Override
        public boolean whole() {
            return false;
        }
    }

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final Purse purse = new Purse();
    private final StringBuilder log = new StringBuilder();
    private final Logger logger = Logger.getAnonymousLogger();
    private Rules rules = new Rules(2, 12, 5_000_000, List.of(new Rules.Need(1, 100_000), new Rules.Need(2, 150_000)), 15_000, 1_000, 2, 2, 1_000_000, List.of(0D, 6D, 14D), 1,
            Map.of(Clan.Role.DEPUTY, Set.of(Rules.Right.INVITE, Rules.Right.KICK, Rules.Right.POINTS, Rules.Right.SPEND)));
    private File file;
    private Book book;
    private Money money;
    private Clans clans;

    @Before
    public void setUp() throws Exception {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.append(r.getMessage()).append('\n');
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        file = new File(dir.getRoot(), "data/clans.txt");
        for (UUID u : new UUID[] {A, B, C}) {
            purse.has.put(u, (double) START);
        }
        open();
    }

    /** As after a crash: nobody has closed the file. */
    private void open() throws IOException {
        purse.dies = 0;
        book = new Book(file, logger);
        money = new Money(book, id -> purse.here && !id.equals("old") ? purse : null, logger);
        clans = new Clans(book, money, () -> rules);
    }

    private void is(Answer wanted, Answer got) {
        assertEquals(wanted, got);
    }

    private void clan(long treasury) {
        is(Answer.DONE, clans.create(A, "Ann", "Wolves"));
        if (treasury > 0) {
            is(Answer.DONE, clans.invest(A, "Ann", treasury));
        }
    }

    private Clan mine() {
        return book.of(A);
    }

    /** All coins there are. */
    private long coins() {
        return Math.round(purse.has.values().stream().mapToDouble(d -> d).sum()) + book.all().stream().mapToLong(Clan::treasury).sum() + book.due().values().stream().mapToLong(d -> d).sum();
    }

    @Test
    public void creating() throws Exception {
        is(Answer.NAME_LENGTH, clans.create(A, "Ann", "x"));
        is(Answer.NAME_LETTERS, clans.create(A, "Ann", "a b"));
        clan(0);
        assertEquals(START - 5_000_000, purse.balance(A), 0);
        assertEquals(1, mine().level());
        is(Answer.HAS_CLAN, clans.create(A, "Ann", "Other"));
        is(Answer.NAME_TAKEN, clans.create(B, "Bob", "WOLVES"));
        purse.has.put(B, 4_999_999D);
        is(Answer.NOT_ENOUGH, clans.create(B, "Bob", "Bears"));
        purse.here = false;
        is(Answer.NO_BANK, clans.create(C, "Cid", "Bears"));
        purse.here = true;
        purse.refuses = true;
        is(Answer.FAILED, clans.create(C, "Cid", "Bears"));
        assertNull(book.of(C));
        open();
        assertEquals("Wolves", mine().name());
        assertEquals("Ann", book.name(A));
        assertEquals(1, book.all().size());
    }

    @Test
    public void namesThatLookAlike() throws Exception {
        is(Answer.DONE, clans.create(A, "Ann", "Alpha"));
        for (String like : new String[] {"A1pha", "AIpha", "A1рhа", "aLPHA"}) {
            is(Answer.NAME_TAKEN, clans.create(B, "Bob", like));
        }
        is(Answer.DONE, clans.create(B, "Bob", "Alph0"));
        is(Answer.NAME_TAKEN, clans.create(C, "Cid", "AlphO"));
        is(Answer.NAME_TAKEN, clans.create(C, "Cid", "A1phо"));
        assertEquals(START, purse.balance(C), 0);
    }

    /** Made while the rule was not as strict: they stay, and each is found by its own name. */
    @Test
    public void olderClansWithSuchNamesStay() throws Exception {
        is(Answer.DONE, clans.create(A, "Ann", "Alpha"));
        book.taken(book.take(B, "Bob", 5_000_000, "purse", START, 0, "A1рhа"), true);
        open();
        assertEquals(2, book.all().size());
        assertEquals(A, book.named("alpha").leader());
        assertEquals(B, book.named("A1рhа").leader());
        is(Answer.DONE, clans.delete(A));
        assertEquals(B, book.named("Alpha").leader());
        is(Answer.NAME_TAKEN, clans.create(C, "Cid", "Alpha"));
        assertTrue(book.due().isEmpty());
    }

    @Test
    public void onlyTheLeaderTakesAndSpends() {
        clan(3_000_000);
        is(Answer.DONE, clans.join(mine().id(), B, "Bob"));
        is(Answer.DONE, clans.invest(B, "Bob", 1000));
        assertEquals(3_001_000, mine().treasury());
        Set<Answer> b = Set.of(Answer.NOT_LEADER, Answer.NOT_DEPUTY);
        for (Answer a : new Answer[] {clans.withdraw(B, "Bob", 1), clans.level(B), clans.point(B), clans.slot(B), clans.color(B, "red"), clans.friendly(B), clans.kick(B, A), clans.pass(B, A),
                clans.delete(B), clans.canInvite(B), clans.spot(B, 1, new Clan.Spot("w", 0, 0, 0, 0, 0))}) {
            is(b.contains(a) ? a : Answer.NOT_LEADER, a);
        }
        for (Answer a : new Answer[] {clans.withdraw(C, "Cid", 1), clans.invest(C, "Cid", 1), clans.level(C), clans.leave(C), clans.friendly(C)}) {
            is(Answer.NO_CLAN, a);
        }
        is(Answer.TREASURY_EMPTY, clans.withdraw(A, "Ann", 3_001_001));
        is(Answer.TREASURY_EMPTY, clans.withdraw(A, "Ann", -5));
        is(Answer.NOT_ENOUGH, clans.invest(B, "Bob", -5));
        is(Answer.DONE, clans.withdraw(A, "Ann", 3_001_000));
        assertEquals(0, mine().treasury());
        assertEquals(START - 5_000_000 + 1000, purse.balance(A), 0);
    }

    @Test
    public void deputies() throws Exception {
        clan(5_000_000);
        long id = mine().id();
        UUID d = new UUID(1, 4);
        UUID e = new UUID(1, 5);
        rules = new Rules(2, 12, 5_000_000, rules.levels(), 15_000, 1_000, 5, 2, 1_000_000, List.of(0D, 6D, 14D), 2, rules.rights());
        for (UUID u : new UUID[] {B, C, d}) {
            is(Answer.DONE, clans.join(id, u, "p"));
        }
        Clan.Spot s = new Clan.Spot("w", 0, 0, 0, 0, 0);
        is(Answer.NOT_DEPUTY, clans.kick(B, C));
        is(Answer.NOT_DEPUTY, clans.point(B));
        is(Answer.NOT_LEADER, clans.withdraw(B, "Bob", 1));
        is(Answer.NOT_LEADER, clans.deputy(B, B, true));
        is(Answer.SELF, clans.deputy(A, A, true));
        is(Answer.NOT_MEMBER, clans.deputy(A, e, true));
        is(Answer.DONE, clans.deputy(A, B, true));
        is(Answer.DONE, clans.deputy(A, C, true));
        is(Answer.MANY_DEPUTIES, clans.deputy(A, d, true));
        is(Answer.MANY_DEPUTIES, clans.canDeputy(A, d));
        is(Answer.DONE, clans.deputy(A, B, true));
        assertEquals("twice is once", Set.of(B, C), mine().deputies());
        assertEquals(Clan.Role.DEPUTY, mine().role(B));
        for (Answer a : new Answer[] {clans.canInvite(B), clans.point(B), clans.level(B), clans.slot(B), clans.spot(B, 1, s)}) {
            is(Answer.DONE, a);
        }
        for (Answer a : new Answer[] {clans.withdraw(B, "Bob", 1), clans.color(B, "red"), clans.friendly(B), clans.pass(B, d), clans.deputy(B, d, true), clans.deputy(B, C, true), clans.delete(B)}) {
            is(Answer.NOT_LEADER, a);
        }
        is(Answer.SAME_RANK, clans.kick(B, A));
        is(Answer.SAME_RANK, clans.kick(B, C));
        is(Answer.DONE, clans.kick(B, d));
        open();
        assertEquals("they are in the file", Set.of(B, C), mine().deputies());
        assertTrue(book.move(B, e));
        assertEquals("also under a new id", Set.of(e, C), mine().deputies());
        is(Answer.DONE, clans.deputy(A, C, false));
        assertEquals(Clan.Role.MEMBER, mine().role(C));
        is(Answer.DONE, clans.pass(A, e));
        assertEquals("the new leader is no deputy, the old one is", Set.of(A), mine().deputies());
        is(Answer.DONE, clans.kick(e, A));
        is(Answer.DONE, clans.join(id, A, "Ann"));
        assertEquals("he comes back as a member", Clan.Role.MEMBER, mine().role(A));
        is(Answer.DONE, clans.deputy(e, A, true));
        is(Answer.DONE, clans.leave(A));
        assertTrue(book.clan(id).deputies().isEmpty());
        List<Clan> all = book.all();
        open();
        assertEquals(all, book.all());
        assertEquals("", log.toString());
    }

    @Test
    public void whoPassesTheClanOnIsADeputy() throws Exception {
        rules = new Rules(2, 12, 0, rules.levels(), 0, 0, 5, 2, 0, List.of(0D), 1, rules.rights());
        clan(0);
        clans.join(mine().id(), B, "Bob");
        clans.join(mine().id(), C, "Cid");
        is(Answer.DONE, clans.deputy(A, B, true));
        is(Answer.DONE, clans.pass(A, C));
        assertEquals("also when there are enough", Set.of(A, B), mine().deputies());
        is(Answer.DONE, clans.deputy(C, A, false));
        is(Answer.MANY_DEPUTIES, clans.deputy(C, A, true));
        open();
        assertEquals(Set.of(B), mine().deputies());
        assertEquals(C, mine().leader());
        Files.writeString(file.toPath(), "1\tLEADER\t" + mine().id() + "\t" + A + "\t.\n", StandardOpenOption.APPEND);
        open();
        assertEquals("a line of an older version", Clan.Role.MEMBER, mine().role(C));
        assertEquals(A, mine().leader());
        assertEquals("", log.toString());
    }

    @Test
    public void onlyTheLeaderMovesAPoint() {
        rules = new Rules(2, 12, 0, rules.levels(), 0, 0, 5, 2, 0, List.of(0D, 0D, 5D), 1, rules.rights());
        clan(0);
        clans.join(mine().id(), B, "Bob");
        Clan.Spot one = new Clan.Spot("w", 1, 1, 1, 0, 0);
        Clan.Spot two = new Clan.Spot("w", 2, 2, 2, 0, 0);
        is(Answer.NOT_DEPUTY, clans.spot(B, 1, one));
        clans.deputy(A, B, true);
        is(Answer.DONE, clans.spot(B, 1, one));
        is(Answer.MOVE_SPOT, clans.spot(B, 1, two));
        assertEquals(one, mine().spots().get(1));
        is(Answer.DONE, clans.spot(B, 2, two));
        is(Answer.SPOT_LOCKED, clans.spot(B, 3, two));
        is(Answer.DONE, clans.spot(A, 1, two));
        assertEquals(two, mine().spots().get(1));
    }

    /** Off is a choice as well: who has made it does not get what everybody starts with. */
    @Test
    public void whatSomebodyHasChosenStays() throws Exception {
        clan(0);
        assertNull(book.glow(A));
        book.glow(A, Shown.OFF);
        book.glow(B, Shown.LEADER);
        open();
        assertEquals(Shown.OFF, book.glow(A));
        assertEquals(Shown.LEADER, book.glow(B));
        long size = file.length();
        book.glow(A, Shown.OFF);
        assertEquals("the same again is not written", size, file.length());
        book.move(A, C);
        assertNull(book.glow(A));
        assertEquals(Shown.OFF, book.glow(C));
        Files.writeString(file.toPath(), "1\tGLOW\t" + A + "\ttrue\t.\n1\tGLOW\t" + B + "\tfalse\t.\n", StandardOpenOption.APPEND);
        open();
        assertEquals("lines of an older version", "ALWAYS OFF", book.glow(A) + " " + book.glow(B));
    }

    /** What cannot be is not in the file either. */
    @Test
    public void aSenselessChangeLeavesNothing() throws Exception {
        clan(1000);
        long id = mine().id();
        long size = file.length();
        is(Answer.FAILED, clans.set(mine(), "treasury", 5_000_000_000_000L));
        is(Answer.FAILED, clans.set(mine(), "points", Book.MOST + 1));
        try {
            book.leave(id, B, true); // somebody else was faster
            throw new AssertionError();
        } catch (Book.Refused e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not a member"));
        }
        try {
            book.level(77, 0, 0);
            throw new AssertionError();
        } catch (Book.Refused e) {
            assertEquals(size, file.length());
        }
        assertFalse("it is not the disk", log.toString().contains("disk"));
        is(Answer.DONE, clans.friendly(A));
        log.setLength(0);
        open();
        assertEquals(1000, mine().treasury());
        assertTrue(mine().friendly());
        assertEquals("", log.toString());
    }

    /** Payments of an economy that was taken off the server do not stop everybody else. */
    @Test
    public void aBankThatIsGone() throws Exception {
        clan(10_000);
        clans.join(mine().id(), B, "Bob");
        Purse old = new Purse();
        long lost = book.take(B, "Bob", 700, "old", 1000, mine().id(), "");
        book.out(mine().id(), A, "Ann", 5000);
        long open = book.pay(A, 5000, "old", 0);
        is(Answer.DONE, clans.create(C, "Cid", "Bears"));
        is(Answer.DONE, clans.invest(B, "Bob", 5)); // he too: what is open lies in another economy
        assertEquals("not a second time, he may have them", 5000, (long) book.due().get(A));
        double before = purse.balance(A);
        money.payAll();
        assertEquals(before, purse.balance(A), 0);
        book.out(mine().id(), A, "Ann", 40);
        money.payAll();
        assertEquals("what is owed for something else", before + 40, purse.balance(A), 0);
        old.has.put(B, 300D);
        old.has.put(A, 0D);
        money = new Money(book, id -> id.equals("old") ? old : purse, logger); // it is back
        clans = new Clans(book, money, () -> rules);
        long treasury = mine().treasury();
        money.payAll();
        assertEquals("he had paid", treasury + 700, mine().treasury());
        assertEquals("she had not got them", before + 5040, purse.balance(A), 0);
        assertTrue(lost != open && book.due().isEmpty() && book.taking().isEmpty() && book.paying().isEmpty());
        is(Answer.DONE, clans.invest(B, "Bob", 5));
    }

    private Object disk;

    /** @param works whether the file can be written */
    private void disk(boolean works) {
        try {
            java.lang.reflect.Field out = Book.class.getDeclaredField("out");
            out.setAccessible(true);
            disk = disk == null ? out.get(book) : disk;
            out.set(book, works ? disk : null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The disk is full at the worst moment, and he spends coins before it works again. */
    @Test
    public void aFullDiskAfterTheCoinsHaveMoved() throws Exception {
        clan(10_000);
        purse.moved = () -> disk(false);
        double before = purse.balance(A);
        is(Answer.PAID_LATER, clans.invest(A, "Ann", 900));
        purse.moved = () -> { };
        assertEquals(before - 900, purse.balance(A), 0);
        purse.has.merge(A, -33D, Double::sum);
        money.payAll();
        disk(true);
        money.payAll();
        assertEquals(10_900, mine().treasury());
        assertTrue(book.taking().isEmpty());
        purse.moved = () -> disk(false);
        clans.withdraw(A, "Ann", 400);
        purse.moved = () -> { };
        purse.has.merge(A, -5D, Double::sum);
        disk(true);
        money.payAll();
        money.payAll();
        assertEquals("once", before - 900 - 33 + 400 - 5, purse.balance(A), 0);
        assertTrue(book.due().isEmpty() && book.paying().isEmpty());
        assertFalse(log.toString(), log.toString().contains("not clear"));
    }

    /** He gets a new id between the look at the debts and the payment. */
    @Test
    public void aMoveInTheMiddleOfAPayment() throws Exception {
        clan(5000);
        purse.refuses = true;
        clans.withdraw(A, "Ann", 5000);
        purse.refuses = false;
        open();
        UUID now = new UUID(3, 3);
        double before = purse.balance(A);
        purse.asked = () -> {
            purse.asked = () -> { };
            try {
                book.move(A, now);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        };
        money.payAll();
        assertEquals("not to the old id", before, purse.balance(A), 0);
        money.payAll();
        money.payAll();
        assertEquals("to the new one, once", 5000, purse.balance(now), 0);
        assertTrue(book.due().isEmpty());
    }

    @Test
    public void rightsAreWhatTheOwnerSays() {
        clan(100);
        clans.join(mine().id(), B, "Bob");
        clans.join(mine().id(), C, "Cid");
        rules = new Rules(2, 12, 0, rules.levels(), 0, 0, 5, 2, 0, List.of(0D), 1, Map.of(Clan.Role.DEPUTY, Set.of(Rules.Right.WITHDRAW), Clan.Role.MEMBER, Set.of(Rules.Right.KICK, Rules.Right.PVP)));
        clans.deputy(A, B, true);
        is(Answer.DONE, clans.withdraw(B, "Bob", 40));
        assertEquals("he gets it himself", START + 40, purse.balance(B), 0);
        is(Answer.NOT_DEPUTY, clans.withdraw(C, "Cid", 40));
        is(Answer.DONE, clans.friendly(C));
        is(Answer.SAME_RANK, clans.kick(C, B));
        is(Answer.NOT_LEADER, clans.kick(B, C));
    }

    @Test
    public void levelsAndPoints() {
        clan(1_000_000);
        is(Answer.FEW_POINTS, clans.level(A));
        is(Answer.DONE, clans.point(A));
        assertEquals("15 000 at level 1", 985_000, mine().treasury());
        is(Answer.DONE, clans.level(A));
        assertEquals("both are taken", "2 0 885000", mine().level() + " " + mine().points() + " " + mine().treasury());
        is(Answer.DONE, clans.point(A));
        is(Answer.DONE, clans.point(A));
        assertEquals("a point costs more now", 885_000 - 32_000, mine().treasury());
        is(Answer.DONE, clans.level(A));
        is(Answer.MAX_LEVEL, clans.level(A));
        is(Answer.DONE, clans.withdraw(A, "Ann", mine().treasury()));
        is(Answer.TREASURY_EMPTY, clans.point(A));
    }

    @Test
    public void places() {
        clan(1_500_000);
        long id = mine().id();
        is(Answer.DONE, clans.join(id, B, "Bob"));
        is(Answer.HAS_CLAN, clans.join(id, B, "Bob"));
        is(Answer.DONE, clans.join(id, C, "Cid"));
        UUID d = new UUID(1, 4);
        is(Answer.FULL, clans.join(id, d, "Dan"));
        is(Answer.FULL, clans.canInvite(A));
        is(Answer.DONE, clans.slot(A));
        assertEquals(500_000, mine().treasury());
        is(Answer.TREASURY_EMPTY, clans.slot(A));
        is(Answer.DONE, clans.join(id, d, "Dan"));
        is(Answer.DONE, clans.invest(A, "Ann", 1_500_000));
        is(Answer.DONE, clans.slot(A));
        is(Answer.ALL_SLOTS, clans.slot(A));
        is(Answer.SELF, clans.kick(A, A));
        is(Answer.DONE, clans.kick(A, B));
        is(Answer.NOT_MEMBER, clans.kick(A, B));
        is(Answer.DONE, clans.leave(C));
        assertNull(book.of(C));
        assertEquals(List.of(d), mine().members());
    }

    @Test
    public void passingAndEnding() throws Exception {
        clan(700);
        long id = mine().id();
        clans.join(id, B, "Bob");
        clans.join(id, C, "Cid");
        is(Answer.LEADER_LEAVES, clans.leave(A));
        is(Answer.NOT_MEMBER, clans.pass(A, new UUID(9, 9)));
        is(Answer.SELF, clans.pass(A, A));
        is(Answer.DONE, clans.pass(A, C));
        assertEquals(C, mine().leader());
        assertEquals(List.of(B, A), mine().members());
        is(Answer.NOT_LEADER, clans.delete(A));
        is(Answer.DONE, clans.delete(C));
        assertEquals("the treasury is his", START + 700, purse.balance(C), 0);
        assertNull(book.of(A));
        assertNull(book.named("Wolves"));
        open();
        assertTrue(book.all().isEmpty() && book.due().isEmpty());
        is(Answer.DONE, clans.create(B, "Bob", "Wolves"));
    }

    @Test
    public void pointsOpenWithTheTimeOfTheLeader() throws Exception {
        clan(0);
        Clan.Spot s = new Clan.Spot("world", 1.5, 64, -2.5, 90, 10);
        is(Answer.DONE, clans.spot(A, 1, s));
        is(Answer.SPOT_LOCKED, clans.spot(A, 2, s));
        is(Answer.SPOT_LOCKED, clans.spot(A, 4, s));
        assertEquals(6 * 3600, clans.wait(mine(), 2));
        for (int i = 0; i < 6 * 3600 - 1; i++) {
            book.second(mine().id(), rules.enough());
        }
        assertEquals(1, clans.wait(mine(), 2));
        book.savePlayed();
        open();
        book.second(mine().id(), rules.enough());
        is(Answer.DONE, clans.spot(A, 2, s));
        is(Answer.SPOT_LOCKED, clans.spot(A, 3, s));
        for (int i = 0; i < 9 * 3600; i++) {
            book.second(mine().id(), rules.enough());
        }
        is(Answer.DONE, clans.spot(A, 3, s));
        assertEquals("more is not counted", 14 * 3600, book.played(mine().id()));
        open();
        assertEquals(s, mine().spots().get(3));
    }

    @Test
    public void aRefusedPaymentComesLater() throws Exception {
        clan(5000);
        purse.refuses = true;
        is(Answer.DONE, clans.withdraw(A, "Ann", 5000));
        assertEquals(5000, (long) book.due().get(A));
        assertEquals(START - 5_000_000 - 5000, purse.balance(A), 0);
        purse.refuses = false;
        open(); // a minute later or after a restart
        money.payAll();
        assertTrue(book.due().isEmpty());
        assertEquals(START - 5_000_000, purse.balance(A), 0);
    }

    /** The server dies inside of every payment, before and after the coins have moved. */
    @Test
    public void deathInTheMiddle() throws Exception {
        for (int when : new int[] {1, 2}) {
            purse.has.put(A, (double) START);
            open();
            purse.dies = when;
            try {
                clans.create(A, "Ann", "Wolves" + when);
            } catch (Death e) {
                open();
            }
            assertTrue(money.recover());
            assertEquals("a clan only when it was paid", when == 2, mine() != null);
            assertEquals(when == 2 ? START - 5_000_000 : START, purse.balance(A), 0);
            if (mine() == null) {
                is(Answer.DONE, clans.create(A, "Ann", "Wolves" + when));
            }
            for (String what : new String[] {"invest", "withdraw", "delete"}) {
                long all = coins();
                purse.dies = when;
                try {
                    Answer a = what.equals("invest") ? clans.invest(A, "Ann", 9000) : what.equals("withdraw") ? clans.withdraw(A, "Ann", 4000) : clans.delete(A);
                    throw new AssertionError(what + " did not reach the bank: " + a);
                } catch (Death e) {
                    open();
                }
                money.payAll();
                assertEquals(what + " " + when, all, coins());
                assertTrue(book.due().isEmpty() && book.taking().isEmpty() && book.paying().isEmpty());
                if (what.equals("invest")) {
                    assertEquals(when == 2 ? 9000 : 0, mine().treasury());
                    if (when == 1) {
                        is(Answer.DONE, clans.invest(A, "Ann", 9000));
                    }
                } else {
                    assertEquals(what.equals("withdraw") ? 5000 : 0, mine() == null ? 0 : mine().treasury());
                }
            }
        }
        assertEquals("", log.toString());
    }

    @Test
    public void whenNobodyCanTellItIsSaid() throws Exception {
        clan(0);
        purse.dies = 1;
        try {
            clans.invest(A, "Ann", 9000);
            throw new AssertionError();
        } catch (Death e) {
            open();
        }
        purse.has.merge(A, 77D, Double::sum); // somebody else has changed it meanwhile
        assertTrue(money.recover());
        assertEquals(0, mine().treasury());
        assertTrue(log.toString(), log.toString().contains("Please look yourself"));
    }

    /** Any mix of everything: no coin comes or goes, and the file says the same as the memory. */
    @Test
    public void anything() throws Exception {
        Random r = new Random(17);
        UUID[] all = new UUID[8];
        for (int i = 0; i < all.length; i++) {
            all[i] = new UUID(7, i);
            purse.has.put(all[i], 30_000_000D);
        }
        long spent = 0;
        long before = coins();
        int done = 0;
        for (int i = 0; i < 6000; i++) {
            UUID who = all[r.nextInt(all.length)];
            UUID other = all[r.nextInt(all.length)];
            Clan c = book.of(who);
            long sum = coins();
            Answer a = switch (r.nextInt(13)) {
                case 0 -> clans.create(who, "p", "clan" + r.nextInt(5));
                case 1, 2 -> clans.invest(who, "p", 1 + r.nextInt(2_000_000));
                case 3 -> clans.withdraw(who, "p", 1 + r.nextInt(2_000_000));
                case 4 -> clans.level(who);
                case 5 -> clans.point(who);
                case 6 -> clans.slot(who);
                case 7 -> c == null ? Answer.NO_CLAN : clans.join(c.id(), other, "p");
                case 8 -> clans.kick(who, other);
                case 9 -> clans.leave(who);
                case 10 -> clans.pass(who, other);
                case 11 -> clans.deputy(who, other, r.nextInt(3) > 0);
                default -> r.nextInt(8) == 0 ? clans.delete(who) : Answer.FAILED;
            };
            done += a == Answer.DONE ? 1 : 0;
            assertTrue("never more", coins() <= sum);
            assertTrue("not done, nothing has changed", a == Answer.DONE || coins() == sum);
            spent += sum - coins();
            for (UUID u : all) {
                assertTrue(purse.balance(u) >= 0);
                Clan x = book.of(u);
                assertTrue(x == null || x.has(u) && x.treasury() >= 0 && x.points() >= 0 && x.members().size() <= rules.places(x)
                        && x.deputies().size() <= rules.deputies() && x.members().containsAll(x.deputies()));
            }
            if (r.nextInt(300) == 0) {
                List<Clan> old = book.all();
                open();
                assertEquals(old, book.all());
            }
        }
        assertTrue(String.valueOf(done), done > 500);
        assertEquals(before, coins() + spent);
        assertEquals("", log.toString());
    }

    @Test
    public void aLongFileBecomesShort() throws Exception {
        clan(1000);
        clans.join(mine().id(), B, "Bob");
        clans.spot(A, 1, new Clan.Spot("world", 1, 2, 3, 4, 5));
        clans.color(A, "gold");
        clans.friendly(A);
        clans.deputy(A, B, true);
        book.glow(B, Shown.LEADER);
        book.glow(A, Shown.OFF);
        book.seen(A, "Anna", "skin==");
        purse.refuses = true;
        clans.withdraw(A, "Ann", 10);
        purse.refuses = false;
        for (int i = 0; i < 10_001; i++) {
            book.color(mine().id(), i % 2 == 0 ? "red" : "blue");
        }
        Clan before = mine();
        open();
        assertEquals(before, mine());
        assertTrue(Files.readAllLines(file.toPath()).size() < 20);
        assertEquals(1, new File(file.getParentFile(), "old").list().length);
        assertEquals("Ann skin== LEADER OFF null 10", book.name(A) + " " + book.skin(A) + " " + book.glow(B) + " " + book.glow(A) + " " + book.glow(C) + " " + book.due().get(A));
        clans.create(C, "Cid", "Bears");
        assertTrue("numbers go on", book.of(C).id() > before.id());
        open();
        assertEquals(before, mine());
    }

    @Test
    public void halfALineHasNotHappened() throws Exception {
        clan(1000);
        Files.writeString(file.toPath(), "1\tPOINTS\t1\t99", StandardOpenOption.APPEND);
        open();
        assertEquals(0, mine().points());
        is(Answer.DONE, clans.friendly(A));
        open();
        assertTrue(mine().friendly());
        assertEquals("", log.toString());
        Files.writeString(file.toPath(), "nonsense\n1\tPOINTS\t77\t5\t0\t.\n", StandardOpenOption.APPEND);
        open();
        assertTrue(log.toString(), log.toString().contains("2 lines cannot be read"));
        assertNotNull(mine());
        assertTrue(new File(file.getPath() + ".broken").exists());
    }

    @Test
    public void aNewIdOfAPlayer() throws Exception {
        clan(100);
        clans.join(mine().id(), B, "Bob");
        UUID a2 = new UUID(2, 1);
        assertTrue(book.move(A, a2));
        assertNull(book.of(A));
        assertEquals(a2, book.of(a2).leader());
        assertEquals("Ann", book.name(a2));
        assertFalse("a second time there is nothing", book.move(A, a2));
        assertTrue(book.move(B, C));
        assertEquals(List.of(C), book.of(a2).members());
        clans.create(A, "Ann", "Second");
        clans.join(book.of(A).id(), B, "Bob");
        clans.invest(A, "Ann", 55);
        assertTrue("he leads two", book.move(A, a2));
        assertEquals("Wolves", book.of(a2).name());
        assertEquals("the member goes on with the other", B, book.named("Second").leader());
        assertTrue(book.move(a2, C)); // into the clan he leads himself
        assertEquals(C, book.of(C).leader());
        assertTrue(book.of(C).members().isEmpty());
        List<Clan> before = book.all();
        open();
        assertEquals(before, book.all());
    }

    /** A button works for its own question, for its own player and once. */
    @Test
    public void questions() {
        Pending<String> p = new Pending<>();
        String one = p.ask(A, "one", 100);
        assertNull("not his", p.take(B, one, 0));
        assertNull(p.take(A, "x", 0));
        String two = p.ask(A, "two", 100);
        assertNull("an older one", p.take(A, one, 0));
        assertEquals("two", p.take(A, two, 99));
        assertNull("only once", p.take(A, two, 99));
        String three = p.ask(A, "three", 100);
        assertNull("too late", p.take(A, three, 100));
        p.ask(B, "four", 200);
        assertEquals(List.of(A), p.late(100));
        assertEquals(List.of(), p.late(100));
        assertEquals(Map.of(B, "four"), p.all());
        assertTrue(p.cancel(B, 100));
        assertFalse(p.cancel(B, 100));
        assertTrue(p.all().isEmpty());
    }

    @Test
    public void invitations() {
        Invites i = new Invites();
        assertTrue(i.ask(A, 1, 0, 100));
        assertFalse(i.ask(A, 1, 50, 100));
        assertTrue(i.ask(A, 2, 60, 100));
        assertEquals(List.of(1L, 2L), i.of(A, 99));
        assertFalse("too late", i.take(A, 1, 100));
        assertTrue(i.take(A, 2, 100));
        assertFalse(i.take(A, 2, 100));
        assertTrue(i.ask(A, 1, 100, 100));
    }
}
