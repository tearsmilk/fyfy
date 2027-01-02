package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.economy.BuiltInEconomy;
import org.bukkit.OfflinePlayer;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class NewIdClaimsTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private File file;

    @Before
    public void data() throws IOException {
        file = new File(dir.getRoot(), "rewards.log");
        write(claim("a", from, 1), claim("b", to, 2), claim("c", other, 3), claim("d", from, 4));
    }

    private static String claim(String id, UUID player, long since) {
        return new Claim(id, player, Claim.Kind.MONEY, "5.0", "builtin", "", since, "").line();
    }

    private void write(String... lines) throws IOException {
        new Journal(file).append(Arrays.asList(lines));
    }

    private Claims open() {
        Claims c = new Claims(null, file, null, null, Logger.getAnonymousLogger());
        c.load();
        return c;
    }

    private static String ids(Claims c, UUID player) {
        return c.of(player).stream().map(x -> x.id).collect(Collectors.joining(","));
    }

    @Test
    public void bothAreKeptAndAreOnTheDisk() throws IOException {
        Claims c = open();
        assertTrue(c.move(from, to));
        for (Claims now : Arrays.asList(c, open())) { // killed right after it
            assertEquals("a,b,d", ids(now, to));
            assertEquals("", ids(now, from));
            assertEquals("c", ids(now, other));
        }
    }

    @Test
    public void aRepeatedMoveChangesNothing() throws IOException {
        Claims c = open();
        assertTrue(c.move(from, to));
        long before = file.length();
        assertFalse(c.move(from, to));
        assertEquals(before, file.length());
        assertFalse(open().move(from, to));
    }

    @Test
    public void whatCameLaterForTheOldIdFollows() throws IOException {
        assertTrue(open().move(from, to));
        write(claim("e", from, 5));
        Claims c = open();
        assertEquals("e", ids(c, from));
        assertTrue(c.move(from, to));
        assertEquals("a,b,d,e", ids(open(), to));
    }

    @Test
    public void andBackAgain() throws IOException {
        Claims c = open();
        assertTrue(c.move(from, to));
        assertTrue(c.move(to, from));
        assertEquals("a,b,d", ids(c, from));
        assertEquals("a,b,d", ids(open(), from));
        assertEquals("", ids(open(), to));
    }

    /** Whatever part of the line reached the disk: everything is with the one or with the other, and the repetition ends it. */
    @Test
    public void killedWhileWriting() throws IOException {
        Claims first = open();
        int start = (int) file.length();
        assertTrue(first.move(from, to));
        byte[] end = Files.readAllBytes(file.toPath());
        for (int n = start; n <= end.length; n++) {
            Files.write(file.toPath(), Arrays.copyOf(end, n));
            Claims c = open();
            boolean done = n == end.length;
            assertEquals("cut at " + n, done ? "" : "a,d", ids(c, from));
            assertEquals("cut at " + n, done ? "a,b,d" : "b", ids(c, to));
            assertEquals(!done, c.move(from, to));
            assertEquals("a,b,d", ids(open(), to));
        }
    }

    @Test
    public void aReceivedOneDoesNotComeBack() throws IOException {
        assertTrue(open().move(from, to));
        write(Journal.line("-", "a"));
        assertEquals("b,d", ids(open(), to));
    }

    /** The id changes while the mountain is still being looked for, then the server dies. */
    @Test
    public void aSeedInUseFollows() throws IOException {
        write(Journal.line("D", "s", from, "item", "source"), Journal.line("T", "s"), Journal.line("P", from, to));
        Claims c = open();
        assertEquals("a,b,d,cs", ids(c, to));
        assertEquals("", ids(c, from));
    }

    @Test
    public void aSeedThatWasNotTakenYetFollows() throws IOException {
        write(Journal.line("D", "s", from, "item", "source"));
        assertTrue(open().move(from, to));
        write(Journal.line("T", "s"));
        assertEquals("a,b,d,cs", ids(open(), to));
    }

    /** The old balance tells whether it arrived, so it stays until that is known. */
    @Test
    public void moneyOnItsWayWaits() throws IOException {
        write(Journal.line("M", "a", 100.0),
                Journal.line("B", "p", from, Claim.Kind.ITEM, "item", "builtin", "", 9, "", 50.0, 100.0));
        Claims c = open();
        assertTrue(c.move(from, to));
        assertEquals("b,d", ids(c, to));
        for (int i = 0; i < 2; i++) { // the file as written, then the shortened one
            List<String> lines = new Journal(file).read();
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("+\ta\t" + from)));
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("B\tp\t" + from)));
            assertEquals("b,d", ids(open(), to));
        }
        write(Journal.line("U", "a")); // settled: it had not arrived
        c = open();
        assertEquals("a", ids(c, from));
        assertTrue(c.move(from, to));
        assertEquals("a,b,d", ids(open(), to));
    }

    @Test
    public void aFullDiskIsNotADoneMove() throws IOException {
        Claims c = open();
        byte[] start = Files.readAllBytes(file.toPath());
        assertTrue(file.delete() && file.mkdir()); // nothing can be written there
        try {
            c.move(from, to);
            fail("not on the disk");
        } catch (IOException expected) {
            assertTrue(file.delete());
        }
        Files.write(file.toPath(), start);
        assertTrue(c.move(from, to)); // the next join
        assertEquals("a,b,d", ids(open(), to));
        assertFalse(c.move(from, to));
        assertEquals(1, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n\\.\n").length);
    }

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[] {OfflinePlayer.class}, (p, m, a) -> id);
    }

    /**
     * The server died in a payment of 5 to one id and in a purchase of the other one, then the id changes before
     * anybody has asked the balances.
     */
    private void decided(boolean done, boolean oldIdIsPaid) throws IOException {
        UUID paid = oldIdIsPaid ? from : to;
        UUID buyer = oldIdIsPaid ? to : from;
        file.delete();
        write(claim("a", paid, 1), Journal.line("M", "a", 100.0),
                Journal.line("B", "p", buyer, Claim.Kind.ITEM, "item", "builtin", "", 9, "", 50.0, 200.0));
        Files.write(new File(dir.getRoot(), "balances.yml").toPath(), ("balances:\n  " + paid + ": " + (done ? 105 : 100)
                + "\n  " + buyer + ": " + (done ? 150 : 200) + "\n").getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy money = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        Claims c = open();
        c.players = NewIdClaimsTest::player;
        c.economies = currency -> money;
        c.decide(from, to);
        c.move(from, to);
        assertTrue(money.move(from, to));
        assertEquals(done ? 255 : 300, money.balance(player(to)), 0);
        for (Claims now : Arrays.asList(c, open())) {
            assertEquals(done ? "p" : "a", ids(now, to));
            assertEquals("", ids(now, from));
            assertEquals(0, (int) now.sizes().get("purchases"));
        }
    }

    @Test
    public void aCrashInAPaymentIsDecidedBeforeTheMoneyMoves() throws IOException {
        decided(true, true);
        decided(true, false);
        decided(false, true);
        decided(false, false);
    }
}
