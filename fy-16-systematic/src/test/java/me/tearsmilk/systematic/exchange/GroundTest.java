package me.tearsmilk.systematic.exchange;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pebbles on the ground where somebody has left, with players and chunks that are saved at other times than the journal. */
public class GroundTest {

    private static final UUID[] WHO = {new UUID(1, 1), new UUID(2, 2), new UUID(3, 3)};

    /** What the game keeps of a player: the pebbles and the number of his last change, always together. */
    private record Data(int n, long number) {}

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private File file;
    private Ledger ledger;
    private final Map<UUID, Data> now = new HashMap<>();
    private Map<UUID, Data> saved = new HashMap<>();
    /** The entities: id -> amount. */
    private Map<String, Integer> chunk = new TreeMap<>();
    private Map<String, Integer> savedChunk = new TreeMap<>();

    @Before
    public void start() throws IOException {
        file = new File(tmp.newFolder(), "data/exchange.txt");
        chunk = new TreeMap<>();
        savedChunk = new TreeMap<>();
        open();
        for (UUID p : WHO) {
            now.put(p, new Data(100, 0));
        }
        saved = new HashMap<>(now);
    }

    private void open() throws IOException {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        ledger = new Ledger(file, quiet);
    }

    private void set(UUID p, int more, long number) {
        now.put(p, new Data(now.get(p).n + more, number));
    }

    /** The steps in the order of the plugin; the server dies after so many of them. */
    private void drop(UUID p, int steps) throws IOException {
        int n = now.get(p).n;
        if (n == 0 || steps == 0) {
            return;
        }
        long number = ledger.drop(p, "P", n, now.get(p).number, "world", 1.5, 64, -7.25);
        if (steps > 1) {
            set(p, -n, number);
            saved.put(p, now.get(p));
        }
        if (steps > 2) {
            ledger.ground(number).forEach(g -> chunk.put(g.id(), g.n()));
        }
    }

    private void pick(UUID p, String id, int n, int steps) throws IOException {
        if (steps == 0) {
            return;
        }
        long number = ledger.pick(p, "P", n, now.get(p).number, id);
        assertTrue(number > 0);
        if (steps > 1) {
            set(p, n, number);
        }
        if (steps > 2) {
            saved.put(p, now.get(p));
        }
        if (steps > 3) {
            chunk.computeIfPresent(id, (k, v) -> v == n ? null : v - n);
        }
    }

    /** Everything is as it was saved last, the journal is whole. Then what the plugin does. */
    private void dies() throws IOException {
        open();
        now.putAll(saved);
        chunk = new TreeMap<>();
        savedChunk.forEach((id, n) -> { // the chunk is loaded
            if (ledger.ground(id) != null) {
                chunk.put(id, ledger.ground(id).n());
            }
        });
        ledger.ground().forEach(g -> chunk.putIfAbsent(g.id(), g.n()));
        for (UUID p : WHO) { // he comes in
            for (Ledger.Op op : ledger.open(p, now.get(p).number)) {
                if (op.delta() > 0) {
                    ledger.back(p, op);
                } else {
                    set(p, Math.max(op.delta(), -now.get(p).n), op.seq());
                    saved.put(p, now.get(p));
                }
            }
            int n = ledger.box(p);
            if (n > 0) {
                set(p, n, ledger.out(p, n, now.get(p).number));
                saved.put(p, now.get(p));
            }
        }
    }

    private int all() {
        return now.values().stream().mapToInt(Data::n).sum() + chunk.values().stream().mapToInt(i -> i).sum();
    }

    private void saveChunk() {
        savedChunk = new TreeMap<>(chunk);
    }

    @Test
    public void stacksAndWhereTheyLie() throws IOException {
        long id = ledger.drop(WHO[0], "Ann", 150, 0, "my world", 1.5, -60, -7.25);
        assertEquals("[Ground[id=" + id + "-0, n=64, world=my world, x=1.5, y=-60.0, z=-7.25], Ground[id=" + id + "-1, n=64, world=my world, x=1.5, y=-60.0, z=-7.25], Ground[id=" + id
                + "-2, n=22, world=my world, x=1.5, y=-60.0, z=-7.25]]", ledger.ground(id).toString());
        open();
        assertEquals(3, ledger.ground(id).size());
        assertEquals("not so many", 0, ledger.pick(WHO[1], "Bob", 65, 0, id + "-0"));
        assertEquals("no such one", 0, ledger.pick(WHO[1], "Bob", 1, 0, id + "-7"));
        assertEquals(0, ledger.pick(WHO[1], "Bob", 0, 0, id + "-0"));
        long bob = ledger.pick(WHO[1], "Bob", 60, 0, id + "-0");
        assertEquals(4, ledger.ground(id + "-0").n());
        assertEquals("he was full, the rest is for the next", 0, ledger.pick(WHO[2], "Cat", 5, 0, id + "-0"));
        assertTrue(ledger.pick(WHO[2], "Cat", 4, 0, id + "-0") > bob);
        assertNull(ledger.ground(id + "-0"));
        ledger.gone(id + "-1");
        ledger.gone(id + "-1");
        ledger.gone("nonsense");
        open();
        assertEquals("[" + id + "-2]", ledger.ground().stream().map(Ledger.Ground::id).toList().toString());
        assertEquals("burnt is burnt", 0, ledger.pick(WHO[1], "Bob", 1, bob, id + "-1"));
    }

    /** Wherever the server dies in a drop, with a chunk that was saved before it or after it. */
    @Test
    public void deathInADrop() throws IOException {
        for (int steps = 0; steps <= 3; steps++) {
            for (boolean after : new boolean[] {false, true}) {
                String where = "after step " + steps + ", chunk saved: " + after;
                drop(WHO[0], steps);
                if (after) {
                    saveChunk();
                }
                dies();
                assertEquals(where, 300, all());
                assertEquals(where, steps == 0 ? 100 : 0, now.get(WHO[0]).n);
                dies();
                assertEquals("again, " + where, 300, all());
                for (Ledger.Ground g : ledger.ground()) { // he takes them again, everything is saved
                    pick(WHO[0], g.id(), g.n(), 4);
                }
                saveChunk();
            }
        }
    }

    /** Wherever it dies in picking up, by himself or by somebody else; the chunk still has them or has them no more. */
    @Test
    public void deathInPickingUp() throws IOException {
        for (UUID taker : new UUID[] {WHO[0], WHO[1]}) {
            for (int steps = 0; steps <= 4; steps++) {
                for (int n : new int[] {64, 10}) {
                    for (boolean after : new boolean[] {false, true}) {
                        String where = taker + " takes " + n + ", after step " + steps + ", chunk saved: " + after;
                        start();
                        drop(WHO[0], 3);
                        saveChunk();
                        String id = ledger.ground().stream().filter(g -> g.n() >= n).findFirst().orElseThrow().id();
                        pick(taker, id, n, steps);
                        if (after) {
                            saveChunk();
                        }
                        dies();
                        assertEquals(where, 300, all());
                        assertEquals(where, (taker == WHO[0] ? 0 : 100) + (steps == 0 ? 0 : n), now.get(taker).n);
                        dies();
                        assertEquals("again, " + where, 300, all());
                    }
                }
            }
        }
    }

    /** Burnt, and the chunk still has it: it does not come back. */
    @Test
    public void whatIsGoneStaysGone() throws IOException {
        drop(WHO[0], 3);
        saveChunk();
        String id = ledger.ground().get(0).id();
        ledger.gone(id);
        chunk.remove(id);
        dies();
        assertEquals("a stack of 64 is burnt", 236, all());
        assertEquals(1, chunk.size());
    }

    @Test
    public void anythingAtAnyTime() throws IOException {
        Random random = new Random(8);
        int crashes = 0;
        int lost = 0;
        for (int i = 0; i < 4000; i++) {
            UUID p = WHO[random.nextInt(3)];
            boolean dies = random.nextInt(4) == 0;
            int steps = dies ? random.nextInt(5) : 4;
            Ledger.Ground g = ledger.ground().isEmpty() ? null : ledger.ground().get(random.nextInt(ledger.ground().size()));
            switch (random.nextInt(5)) {
                case 0 -> drop(p, Math.min(3, steps));
                case 1, 2 -> {
                    if (g != null) {
                        pick(p, g.id(), 1 + random.nextInt(g.n()), steps);
                    }
                }
                case 3 -> {
                    if (g != null && random.nextInt(20) == 0 && lost < 200) {
                        ledger.gone(g.id());
                        chunk.remove(g.id());
                        lost += g.n();
                    }
                }
                default -> saveChunk();
            }
            if (random.nextInt(3) == 0) {
                saved.put(p, now.get(p)); // the game saves him now and then
            }
            if (dies) {
                crashes++;
                dies();
            }
            if (dies || steps == 4) {
                assertEquals("round " + i, 300 - lost, all());
            }
        }
        assertTrue(crashes + " " + lost, crashes > 800 && lost > 100);
        ledger.close();
        open();
        assertEquals(300 - lost, all());
    }

    /** A new id for the one who has left does not change what lies there; a long file keeps it. */
    @Test
    public void aLongFileKeepsThem() throws IOException {
        long id = ledger.drop(WHO[0], "Ann", 70, 0, "world", 1, 2, 3);
        long carried = 0;
        for (int i = 0; i < 10_100; i++) {
            ledger.box(WHO[1], "Bob", 2, "x");
            carried = ledger.out(WHO[1], 2, carried);
        }
        ledger.move(WHO[0], WHO[2]);
        ledger.close();
        long size = file.length();
        open();
        assertTrue(file.length() < size / 100);
        assertEquals("[64, 6]", ledger.ground(id).stream().map(Ledger.Ground::n).toList().toString());
        assertTrue(ledger.pick(WHO[1], "Bob", 6, carried, id + "-1") > carried);
    }
}
