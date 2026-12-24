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
        log.money(m, "vault", 12.5);
        log = new MoveLog(f);
        assertNotNull("goes on after a crash", log.open("STEVE"));
        assertNull("not bound before the end", log.linked("Steve"));
        assertEquals(LICENCE, log.open("steve").to);
        assertEquals(12.5, log.money(log.open("steve"), "vault"), 0);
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

    /** The start balance of a new account is not added, and a second time changes nothing. */
    @Test
    public void money() throws IOException {
        File f = new File(dir.getRoot(), "balances.yml");
        Files.write(f.toPath(), ("balances:\n  " + OLD + ": 250.5\n  " + LICENCE + ": 100.0\n").getBytes(StandardCharsets.UTF_8));
        me.tearsmilk.startyfy.economy.BuiltInEconomy e = new me.tearsmilk.startyfy.economy.BuiltInEconomy(dir.getRoot(), java.util.logging.Logger.getAnonymousLogger());
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 250.5\n", text(f));
        e.move(OLD, LICENCE);
        assertEquals("balances:\n  " + LICENCE + ": 250.5\n", text(f));
        e.move(LICENCE, OLD);
        assertEquals("balances:\n  " + OLD + ": 250.5\n", text(f));
    }
}
