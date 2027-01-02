package me.tearsmilk.startyfy.identity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class IdentityLogicTest {

    private static final class Kill extends RuntimeException { }

    private static final UUID OLD = Identities.offline("Steve");
    private static final UUID LICENCE = new UUID(0x1234_5678_1234_4678L, 0x8234_5678_1234_5678L);

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();
    private File world;
    private File backups;

    @Before
    public void world() throws IOException {
        world = dir.newFolder("world");
        backups = new File(dir.getRoot(), "backups");
        Files.write(new File(world, "level.dat").toPath(), new byte[1]);
    }

    private static Move move(long n, UUID from, UUID to) {
        return new Move(n, "Steve", from, to, from.equals(LICENCE), "Steve", false);
    }

    private PlayerFiles files() {
        return new PlayerFiles(world, backups);
    }

    private File file(String kind, UUID id, String end) {
        return new File(files().folder(kind), id + end);
    }

    private void write(String kind, UUID id, String end, String text) throws IOException {
        File f = file(kind, id, end);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String text(File f) throws IOException {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
    }

    private String read(String kind, UUID id, String end) throws IOException {
        return text(file(kind, id, end));
    }

    private void player(UUID id, String who) throws IOException {
        write("data", id, ".dat", who + " things");
        write("data", id, ".dat_old", who + " things before");
        write("stats", id, ".json", who + " stats");
        write("advancements", id, ".json", who + " advancements");
    }

    private void has(UUID id, String who) throws IOException {
        assertEquals(who == null ? null : who + " things", read("data", id, ".dat"));
        assertEquals(who == null ? null : who + " things before", read("data", id, ".dat_old"));
        assertEquals(who == null ? null : who + " stats", read("stats", id, ".json"));
        assertEquals(who == null ? null : who + " advancements", read("advancements", id, ".json"));
    }

    private void nothing(UUID id) throws IOException {
        for (String[] f : new String[][] {{"data", ".dat"}, {"data", ".dat_old"}, {"stats", ".json"}, {"advancements", ".json"}}) {
            Files.deleteIfExists(file(f[0], id, f[1]).toPath());
        }
    }

    @Test
    public void bothLayouts() throws IOException {
        for (boolean together : new boolean[] {false, true}) {
            if (together) {
                assertTrue(new File(world, "players").mkdir());
            }
            assertEquals(new File(world, together ? "players/data" : "playerdata"), files().folder("data"));
            assertEquals(new File(world, together ? "players/stats" : "stats"), files().folder("stats"));
            player(OLD, "his");
            files().move(move(together ? 2 : 1, OLD, LICENCE));
            has(LICENCE, "his");
            has(OLD, null);
        }
        File deep = new File(world, "dimensions/minecraft/overworld");
        assertTrue(deep.mkdirs());
        assertEquals(world.getAbsoluteFile(), PlayerFiles.root(deep));
        assertEquals(world.getAbsoluteFile(), PlayerFiles.root(world));
    }

    /** Killed after every single step and done again: one set of things, whatever was there before. */
    @Test
    public void killedAtEveryStep() throws IOException {
        for (boolean other : new boolean[] {false, true}) {
            int steps = 0;
            for (boolean killed = true; killed; steps++) {
                Move m = move(steps * 2L + (other ? 1001 : 1), OLD, LICENCE);
                player(OLD, "his");
                nothing(LICENCE);
                if (other) {
                    player(LICENCE, "other");
                }
                PlayerFiles f = files();
                int[] left = {steps};
                f.step = () -> {
                    if (left[0]-- == 0) {
                        throw new Kill();
                    }
                };
                try {
                    f.move(m);
                    killed = false;
                } catch (Kill e) {
                    assertTrue("his things are on the disk at any moment", "his things".equals(read("data", OLD, ".dat")) || "his things".equals(read("data", LICENCE, ".dat")));
                }
                assertEquals(other, files().move(m));
                has(LICENCE, "his");
                has(OLD, null);
                assertEquals("what the licence had is kept", other ? "other things" : null, text(new File(files().backup(m), "to/data/" + LICENCE + ".dat")));
                assertEquals("his things", text(new File(files().backup(m), "from/data/" + OLD + ".dat")));
            }
            assertTrue("steps " + steps, steps > 10);
        }
    }

    /** There and back and there again: what lies in the backups never comes back. */
    @Test
    public void noSecondCopy() throws IOException {
        player(OLD, "first");
        files().move(move(1, OLD, LICENCE));
        player(LICENCE, "second");
        files().move(move(2, LICENCE, OLD));
        has(OLD, "second");
        has(LICENCE, null);
        player(OLD, "third");
        assertFalse(files().move(move(3, OLD, LICENCE)));
        has(LICENCE, "third");
        has(OLD, null);
    }

    @Test
    public void whoNeverPlayedTakesNothingAway() throws IOException {
        player(LICENCE, "his");
        assertFalse(files().move(move(1, OLD, LICENCE)));
        has(LICENCE, "his");
    }

    /** A file only the other side had must not mix with his. */
    @Test
    public void noMixture() throws IOException {
        write("data", OLD, ".dat", "his things");
        player(LICENCE, "other");
        files().move(move(1, OLD, LICENCE));
        assertEquals("his things", read("data", LICENCE, ".dat"));
        assertNull(read("data", LICENCE, ".dat_old"));
        assertNull(read("stats", LICENCE, ".json"));
    }

    @Test
    public void theLog() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        Move m = log.begin("Steve", OLD, LICENCE, false, "Steve");
        log.money(m, "vault", new Purses.State(12.5, "taken", 3));
        log.later(m, Foreign.STEPS);
        log = new MoveLog(f);
        assertNotNull("goes on after a crash", log.open("STEVE"));
        assertNull("not bound before the end", log.linked("Steve"));
        assertEquals(LICENCE, log.open("steve").to);
        assertEquals(12.5, log.money(log.open("steve"), "vault").sum, 0);
        assertEquals("taken", log.money(log.open("steve"), "vault").stage);
        assertEquals(Foreign.STEPS, log.later(log.open("steve")));
        log.later(m, Collections.singleton("money"));
        assertNull(log.money(log.open("steve"), "points"));
        assertEquals("the same one goes on", m.number, log.begin("Steve", OLD, LICENCE, false, "Steve").number);
        try {
            log.begin("Steve", LICENCE, OLD, true, "Steve");
            fail("two moves at once");
        } catch (IOException e) {
            // so it must be
        }
        assertEquals(m.number - 1, log.complete());
        log.done(log.open("steve"));
        log = new MoveLog(f);
        assertNull(log.open("Steve"));
        assertEquals(LICENCE, log.linked("sTeve"));
        assertEquals(LICENCE, log.current(OLD));
        assertEquals(LICENCE, log.current(LICENCE));
        assertEquals(OLD, log.previous(LICENCE));
        assertNull(log.previous(OLD));
        assertEquals(Collections.singletonMap("Steve", LICENCE), log.links());

        assertEquals("what was not done is not forgotten with the end of the move", Collections.singleton("money"), log.later(log.later().get(0)));
        log.later(log.later().get(0), Collections.emptySet());
        assertTrue(new MoveLog(f).later().isEmpty());

        log.done(log.begin("Steve", LICENCE, OLD, true, "Steve"));
        log = new MoveLog(f);
        assertNull(log.linked("Steve"));
        assertEquals(OLD, log.current(LICENCE));
        assertEquals(OLD, log.current(OLD));
        assertEquals(LICENCE, log.previous(OLD));
        assertTrue(log.links().isEmpty());
    }

    /** A part that was switched off gets exactly what it has missed, in order. */
    @Test
    public void marks() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        log.clock = () -> 0;
        log.done(log.begin("A", new UUID(1, 1), new UUID(1, 2), false, "A"));
        log.mark(Arrays.asList("homes", "claims"), 1);
        log.done(log.begin("A", new UUID(1, 2), new UUID(1, 1), true, "A"));
        log.mark(Collections.singleton("claims"), 2);
        Move open = log.begin("B", new UUID(2, 1), new UUID(2, 2), false, "B");
        log.done(log.begin("C", new UUID(3, 1), new UUID(3, 2), false, "C"));
        log = new MoveLog(f);
        assertEquals(1, log.mark("homes"));
        assertEquals(0, log.mark("skins"));
        assertEquals(2, log.after(log.mark("homes")).size());
        assertEquals(new UUID(1, 2), log.after(1).get(0).from);
        assertEquals("the open one comes later", 2, log.complete());
        assertEquals(1, log.after(log.mark("claims")).size());
        assertEquals(open.number, log.open().iterator().next().number);
    }

    /** The list was deleted, the backups stay: an old backup is never taken for the new move. */
    @Test
    public void aDeletedListBringsNothingBack() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        log.clock = () -> 100;
        Move first = log.begin("Steve", OLD, LICENCE, false, "Steve");
        player(OLD, "first");
        files().move(first);
        assertTrue(f.delete());
        log = new MoveLog(f);
        log.clock = () -> 200;
        player(LICENCE, "now");
        files().move(log.begin("Steve", OLD, LICENCE, false, "Steve"));
        has(LICENCE, "now");
    }

    @Test
    public void damagedMeansNoStart() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        log.done(log.begin("Steve", OLD, LICENCE, false, "Steve"));
        Files.write(f.toPath(), text(f).replace(LICENCE.toString(), "nonsense").getBytes(StandardCharsets.UTF_8));
        try {
            new MoveLog(f);
            fail("read");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("damaged"));
        }
    }

    private me.tearsmilk.startyfy.economy.BuiltInEconomy economy() {
        return new me.tearsmilk.startyfy.economy.BuiltInEconomy(dir.getRoot(), java.util.logging.Logger.getAnonymousLogger());
    }

    /** A second time changes nothing, and nothing is written over what is there. */
    @Test
    public void ownMoney() throws IOException {
        File f = new File(dir.getRoot(), "balances.yml");
        Files.write(f.toPath(), ("balances:\n  " + OLD + ": 250.5\n  " + LICENCE + ": 100.0\n").getBytes(StandardCharsets.UTF_8));
        me.tearsmilk.startyfy.economy.BuiltInEconomy e = economy();
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 350.5\n", text(f));
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 350.5\n", text(f));
        e.move(LICENCE, OLD);
        assertEquals("balances:\n  " + OLD + ": 350.5\n", text(f));
    }

    /** balances.yml cannot be written: the move is in balances.log all the same, once, and balances.yml gets it later. */
    @Test
    public void ownMoneyOnAFullDisk() throws IOException {
        File f = new File(dir.getRoot(), "balances.yml");
        Files.write(f.toPath(), ("balances:\n  " + OLD + ": 7.0\n").getBytes(StandardCharsets.UTF_8));
        me.tearsmilk.startyfy.economy.BuiltInEconomy e = economy();
        File block = new File(dir.getRoot(), "balances.yml.tmp");
        assertTrue(new File(block, "x").mkdirs());
        for (int i = 0; i < 2; i++) {
            e.move(OLD, LICENCE);
            assertTrue("try " + i, text(f).contains(OLD.toString()));
            me.tearsmilk.startyfy.economy.BuiltInEconomy after = economy(); // as after a crash
            assertEquals(7.0, after.balance(LICENCE), 1e-9);
            assertEquals(0.0, after.balance(OLD), 1e-9);
        }
        assertTrue(new File(block, "x").delete() && block.delete());
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 7.0\n", text(f));
    }

    @Test
    public void aCorrectedFileIsReadAgain() throws IOException {
        File f = new File(dir.getRoot(), "balances.yml");
        Files.write(f.toPath(), "balances: [".getBytes(StandardCharsets.UTF_8));
        me.tearsmilk.startyfy.economy.BuiltInEconomy e = economy();
        assertFalse(e.available());
        Files.write(f.toPath(), ("balances:\n  " + OLD + ": 7.0\n").getBytes(StandardCharsets.UTF_8));
        e.retry();
        assertTrue(e.available());
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 7.0\n", text(f));
    }

    /** An economy of another plugin that can die before or after every change. */
    private static final class Bank implements me.tearsmilk.startyfy.economy.Economy {
        final java.util.Map<UUID, Double> all = new java.util.HashMap<>();
        final String id;
        boolean byName;
        int kill = -1;
        boolean refuses;

        Bank(String id) {
            this.id = id;
        }

        private UUID key(org.bukkit.OfflinePlayer p) {
            return byName ? OLD : p.getUniqueId();
        }

        private void change(org.bukkit.OfflinePlayer p, double by) {
            if (kill-- == 0) {
                throw new Kill();
            }
            all.merge(key(p), by, Double::sum);
            if (kill-- == 0) {
                throw new Kill();
            }
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public double balance(org.bukkit.OfflinePlayer p) {
            return all.getOrDefault(key(p), 0D);
        }

        @Override
        public boolean withdraw(org.bukkit.OfflinePlayer p, double amount) {
            if (balance(p) < amount) {
                return false;
            }
            change(p, -amount);
            return true;
        }

        @Override
        public boolean deposit(org.bukkit.OfflinePlayer p, double amount) {
            if (refuses) {
                return false;
            }
            change(p, amount);
            return true;
        }
    }

    private static org.bukkit.OfflinePlayer owner(UUID id) {
        return (org.bukkit.OfflinePlayer) java.lang.reflect.Proxy.newProxyInstance(IdentityLogicTest.class.getClassLoader(), new Class<?>[] {org.bukkit.OfflinePlayer.class}, (p, m, a) -> id);
    }

    /** Killed before and after every payment, the new account had something or not: the sum is always the same. */
    @Test
    public void moneyOfAnotherPlugin() throws IOException {
        for (double other : new double[] {0, 40}) {
            for (int kill = -1; kill < 4; kill++) {
                File f = new File(dir.getRoot(), "money" + other + kill + ".txt");
                MoveLog log = new MoveLog(f);
                Move m = log.begin("Steve", OLD, LICENCE, false, "Steve");
                Bank bank = new Bank("vault");
                bank.all.put(OLD, 250.5);
                bank.all.put(LICENCE, other);
                bank.kill = kill;
                boolean killed = false;
                try {
                    Purses.move(log, m, bank, owner(OLD), owner(LICENCE));
                } catch (Kill e) {
                    killed = true;
                }
                assertEquals(kill >= 0, killed);
                bank.kill = -1;
                for (int i = 0; i < 2; i++) {
                    Purses.move(new MoveLog(f), m, bank, owner(OLD), owner(LICENCE));
                    assertEquals("kill " + kill, 0, bank.all.get(OLD), 0.001);
                    assertEquals("kill " + kill, 250.5 + other, bank.all.get(LICENCE), 0.001);
                }
            }
        }
    }

    /** The payment was refused, he plays on and earns as much himself: that is not the payment. */
    @Test
    public void aRefusedPaymentIsStillOwed() throws IOException {
        File f = new File(dir.getRoot(), "owed.txt");
        MoveLog log = new MoveLog(f);
        Move m = log.begin("Steve", OLD, LICENCE, false, "Steve");
        Bank bank = new Bank("vault");
        bank.all.put(OLD, 500D);
        bank.all.put(LICENCE, 100D);
        bank.refuses = true;
        for (int i = 0; i < 2; i++) {
            try {
                Purses.move(new MoveLog(f), m, bank, owner(OLD), owner(LICENCE));
                fail("paid");
            } catch (IOException e) {
                bank.all.merge(LICENCE, 500D, Double::sum);
            }
        }
        bank.refuses = false;
        for (int i = 0; i < 2; i++) {
            Purses.move(new MoveLog(f), m, bank, owner(OLD), owner(LICENCE));
            assertEquals(1600, bank.all.get(LICENCE), 0);
            assertEquals(0, bank.all.get(OLD), 0);
        }
    }

    /** PlayerPoints that is also the economy of Vault, and one that goes by the name: nothing is wiped, nothing doubled. */
    @Test
    public void onePurseTwoNames() throws IOException {
        MoveLog log = new MoveLog(new File(dir.getRoot(), "one.txt"));
        Move m = log.begin("Steve", OLD, LICENCE, false, "Steve");
        Bank vault = new Bank("vault");
        Bank points = new Bank("points");
        vault.all.put(OLD, 30D);
        Purses.move(log, m, vault, owner(OLD), owner(LICENCE));
        points.all.putAll(vault.all);
        Purses.move(log, m, points, owner(OLD), owner(LICENCE));
        assertEquals(30, points.all.get(LICENCE), 0);
        Bank named = new Bank("cmi");
        named.byName = true;
        named.all.put(OLD, 12D);
        Purses.move(log, m, named, owner(OLD), owner(LICENCE));
        assertEquals(12, named.all.get(OLD), 0);
    }

    /** One licence after another, one player after another: everybody finds only himself. */
    @Test
    public void theLicenceGoesToAnother() throws IOException {
        MoveLog log = new MoveLog(new File(dir.getRoot(), "identity.txt"));
        UUID bob = Identities.offline("Bob");
        UUID second = new UUID(5, 5);
        log.done(log.begin("Steve", OLD, LICENCE, false, "Steve"));
        log.done(log.begin("Steve", LICENCE, OLD, true, "Steve"));
        log.done(log.begin("Steve", OLD, second, false, "Steve"));
        assertEquals("what lies under the first licence is his", second, log.current(LICENCE));
        log.done(log.begin("Steve", second, OLD, true, "Steve"));
        assertEquals(second, log.previous(OLD));
        log.done(log.begin("Bob", bob, second, false, "Bob"));
        assertEquals(second, log.current(bob));
        assertEquals(second, log.current(second));
        assertEquals(OLD, log.current(OLD));
        assertEquals(bob, log.previous(second));
        assertNull("this one is Bob now", log.previous(OLD));
    }

    /** Every plugin asks previous() at each join and moves what it finds there: it must never name what is somebody else's. */
    @Test
    public void steveNeverGetsWhatIsBobs() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        UUID bob = Identities.offline("Bob");
        log.done(log.begin("Steve", OLD, LICENCE, false, "Steve"));
        assertEquals(OLD, log.previous(LICENCE));
        log.done(log.begin("Steve", LICENCE, OLD, true, "Steve"));
        assertEquals("nobody else has it", LICENCE, log.previous(OLD));
        log.done(log.begin("Bob", bob, LICENCE, false, "Bob"));
        for (MoveLog l : new MoveLog[] {log, new MoveLog(f)}) {
            assertNull("Steve joins", l.previous(OLD));
            assertEquals(OLD, l.current(OLD));
            assertEquals("Bob joins", bob, l.previous(LICENCE));
        }
        log.done(log.begin("Bob", LICENCE, bob, true, "Bob"));
        for (MoveLog l : new MoveLog[] {log, new MoveLog(f)}) {
            assertNull("it was Bob's since", l.previous(OLD));
            assertEquals(LICENCE, l.previous(bob));
        }
    }

    /** The wait after a quit has an end whatever the files say; a clock that was set back does not lock him out. */
    @Test
    public void theWaitEnds() {
        assertTrue(Identities.fresh(1000L, 1000L));
        assertTrue(Identities.fresh(1000L, 1699L));
        assertFalse(Identities.fresh(1000L, 1700L));
        assertFalse(Identities.fresh(1000L, 900L));
        assertFalse(Identities.fresh(null, 900L));
    }

    /** Steve's groups are still under the licence when it goes to Bob: Bob has to wait, or Steve gets his. */
    @Test
    public void aRestInTheWay() throws IOException {
        MoveLog log = new MoveLog(new File(dir.getRoot(), "identity.txt"));
        UUID bob = Identities.offline("Bob");
        UUID other = new UUID(7, 7);
        Move back = log.begin("Steve", LICENCE, OLD, true, "Steve");
        log.later(back, Collections.singleton("groups"));
        assertEquals("open under another name", 1, log.inTheWay("Bob", bob, LICENCE).size() > 0 ? 1 : 0);
        log.done(back);
        assertEquals(back.number, log.inTheWay("Bob", bob, LICENCE).get(0).number);
        assertEquals(1, log.inTheWay("Steve", OLD, other).size());
        assertEquals("nothing to do with it", 0, log.inTheWay("Bob", bob, other).size());
        log.later(back, Collections.emptySet());
        assertEquals(0, log.inTheWay("Bob", bob, LICENCE).size());
    }

    @Test
    public void onePlayerThereAndBackAndThere() throws IOException {
        File f = new File(dir.getRoot(), "identity.txt");
        MoveLog log = new MoveLog(f);
        for (int i = 0; i < 2; i++) {
            log.done(log.begin("Steve", OLD, LICENCE, false, "Steve"));
            for (MoveLog l : new MoveLog[] {log, new MoveLog(f)}) {
                assertEquals(OLD, l.previous(LICENCE));
                assertNull(l.previous(OLD));
                assertEquals(LICENCE, l.current(OLD));
            }
            log.done(log.begin("Steve", LICENCE, OLD, true, "Steve"));
            for (MoveLog l : new MoveLog[] {log, new MoveLog(f)}) {
                assertEquals(LICENCE, l.previous(OLD));
                assertNull(l.previous(LICENCE));
                assertEquals(OLD, l.current(LICENCE));
            }
        }
    }
}
