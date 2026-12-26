package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.util.OwnedYaml;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** items.yml and loot.yml are edited by hand while the server runs, without /volcano reload. */
public class HandEditTest {

    private static final String LOOT = "tables:\n  gold:\n    name: Gold\n    entries:\n    - {money: 5, weight: 1}\n    - {money: 7, weight: 2}\n";

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    /** The thread for files: runs when the test says so. */
    private final ArrayDeque<Runnable> writer = new ArrayDeque<>();
    private final List<String> log = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();
    private SavedItems items;
    private LootTables loot;

    @Before
    public void files() throws Exception {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.add(r.getMessage());
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        });
        write("items.yml", "items:\n  old: a\n");
        write("loot.yml", LOOT);
        items = new SavedItems(new OwnedYaml(new File(dir.getRoot(), "items.yml"), logger, writer::add, null));
        items.load();
        loot = new LootTables(new OwnedYaml(new File(dir.getRoot(), "loot.yml"), logger, writer::add, YamlConfiguration::new), items, logger);
        loot.load(new Problems("en_en"));
    }

    private void write(String name, String text) throws Exception {
        Files.write(new File(dir.getRoot(), name).toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private YamlConfiguration disk(String name) {
        return YamlConfiguration.loadConfiguration(new File(dir.getRoot(), name));
    }

    private void flush() {
        while (!writer.isEmpty()) {
            writer.poll().run();
        }
    }

    private File[] copies() {
        return dir.getRoot().listFiles((d, n) -> n.contains("-broken-"));
    }

    @Test
    public void anItemAddedByHandStays() throws Exception {
        write("items.yml", "items:\n  old: a\n  hand: b\n");
        items.put("mine", "c");
        flush();
        assertEquals("[hand, mine, old]", items.names().toString());
        assertEquals("b", disk("items.yml").getString("items.hand"));
        assertEquals("c", disk("items.yml").getString("items.mine"));
        assertTrue(log.toString(), log.toString().contains("items.yml was edited by hand"));
    }

    @Test
    public void ownWritingIsNotTakenForAnEditByHand() {
        items.put("one", "1");
        flush();
        items.put("two", "2");
        items.put("three", "3");
        flush();
        assertEquals("[]", log.toString());
        assertEquals("[old, one, three, two]", items.names().toString());
    }

    @Test
    public void aBrokenEditIsCopiedAndNothingInMemoryIsLost() throws Exception {
        String bad = "items:\n  old: a\n  hand: b\n  : : bad [\n";
        write("items.yml", bad);
        items.put("mine", "c");
        flush();
        assertEquals(1, copies().length);
        assertEquals(bad, new String(Files.readAllBytes(copies()[0].toPath()), StandardCharsets.UTF_8));
        assertEquals("a", disk("items.yml").getString("items.old"));
        assertEquals("c", disk("items.yml").getString("items.mine"));
        assertTrue(log.toString(), log.toString().contains(copies()[0].getName()));
    }

    /** /volcano item save, /volcano reload before the thread for files has come to it, then the next change. */
    @Test
    public void aReloadRightAfterASaveLosesNothing() {
        items.put("first", "1");
        items.load();
        assertTrue("known at once after the reload", items.names().contains("first"));
        items.put("second", "2");
        flush();
        assertEquals("[first, old, second]", items.names().toString());
        assertEquals("1", disk("items.yml").getString("items.first"));
        assertEquals("2", disk("items.yml").getString("items.second"));
    }

    /** The same with real threads: every item ever saved must be there in the end. */
    @Test
    public void savesAndReloadsAtTheSameTimeLoseNothing() throws Exception {
        java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
        SavedItems s = new SavedItems(new OwnedYaml(new File(dir.getRoot(), "items.yml"), logger, io, null));
        s.load();
        Thread reloads = new Thread(() -> {
            for (int i = 0; i < 100; i++) {
                s.load();
            }
        });
        reloads.start();
        for (int i = 0; i < 100; i++) {
            s.put("n" + i, "x");
        }
        reloads.join();
        io.shutdown();
        assertTrue(io.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(101, s.names().size());
        assertEquals(101, disk("items.yml").getConfigurationSection("items").getKeys(false).size());
    }

    /** The thread for files comes in the middle of a reload: it has to wait, or the change is in neither version. */
    @Test
    public void nothingIsWrittenInTheMiddleOfAReload() throws Exception {
        List<Thread> started = new ArrayList<>();
        OwnedYaml file = new OwnedYaml(new File(dir.getRoot(), "items.yml"), logger, writer::add, () -> {
            Thread t = new Thread(this::flush); // asked for while the reload is under way
            started.add(t);
            t.start();
            try {
                t.join(500);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return new YamlConfiguration();
        });
        SavedItems s = new SavedItems(file);
        s.load();
        s.put("mine", "c");
        write("items.yml", "items:\n  : : bad [\n");
        s.load();
        started.get(0).join();
        assertEquals("[mine]", s.names().toString());
        assertEquals("c", disk("items.yml").getString("items.mine"));
    }

    @Test
    public void aBrokenItemsFileIsNotSaidToHaveDefaults() throws Exception {
        write("items.yml", "items:\n  : : bad [\n");
        items.load();
        assertTrue(log.toString(), log.get(0).startsWith("items.yml has an error, nothing from it is used until it is fixed"));
        write("loot.yml", "tables:\n  : : bad [\n");
        log.clear();
        loot.load(new Problems("en_en"));
        assertTrue(log.toString(), log.get(0).startsWith("loot.yml has an error, the default settings are used until it is fixed"));
    }

    @Test
    public void aListEditedByHandGetsTheChangeOfTheEditor() throws Exception {
        LootTable.Entry seven = loot.get("gold").entries.get(1);
        // a new list, a new first line, the line of the editor has moved
        write("loot.yml", LOOT.replace("    - {money: 5", "    - {money: 1, weight: 9}\n    - {money: 5") + "  hand:\n    entries:\n    - {money: 3}\n");
        assertTrue(loot.set("gold", seven, "weight", 20L));
        assertTrue(loot.addMoney("gold", 100, 300));
        flush();
        List<LootTable.Entry> now = loot.get("gold").entries;
        assertEquals(4, now.size());
        assertEquals("1.0 9.0", now.get(0).money[0] + " " + now.get(0).weight);
        assertEquals("5.0 1.0", now.get(1).money[0] + " " + now.get(1).weight);
        assertEquals("7.0 20.0", now.get(2).money[0] + " " + now.get(2).weight);
        assertEquals("100.0", String.valueOf(now.get(3).money[0]));
        assertEquals(1, loot.get("hand").entries.size());
        assertEquals(4, disk("loot.yml").getMapList("tables.gold.entries").size());
        assertEquals(1, disk("loot.yml").getMapList("tables.hand.entries").size());
    }

    @Test
    public void theHandWinsWhenBothChangedTheSameLineAndTheConsoleSaysSo() throws Exception {
        LootTable.Entry seven = loot.get("gold").entries.get(1);
        write("loot.yml", LOOT.replace("money: 7, weight: 2", "money: 8, weight: 3"));
        assertTrue(loot.remove("gold", seven));
        flush();
        assertEquals("8.0 3.0", loot.get("gold").entries.get(1).money[0] + " " + loot.get("gold").entries.get(1).weight);
        assertEquals(2, disk("loot.yml").getMapList("tables.gold.entries").size());
        assertTrue(log.toString(), log.toString().contains("1 change(s) made in the game do not fit"));
    }

    @Test
    public void theEditorWorksOnAsBefore() {
        LootTable.Entry five = loot.get("gold").entries.get(0);
        assertTrue(loot.set("gold", five, "weight", 4L));
        assertFalse("the line has changed meanwhile", loot.remove("gold", five));
        assertTrue(loot.set("gold", loot.get("gold").entries.get(0), "chance", 50L));
        flush();
        assertTrue(loot.remove("GOLD", loot.get("gold").entries.get(0)));
        assertTrue(loot.create("new"));
        assertFalse(loot.create("new"));
        assertFalse(loot.create("gold"));
        assertTrue(loot.addSaved("new", "old", 3));
        flush();
        assertEquals("[gold, new]", loot.ids().toString());
        assertEquals("Gold", loot.get("gold").title);
        assertEquals(1, disk("loot.yml").getMapList("tables.gold.entries").size());
        assertEquals("saved:old", disk("loot.yml").getMapList("tables.new.entries").get(0).get("item"));
        assertEquals("[]", log.toString());
    }

    // ---------------------------------------------------------------- found by the review of jar 3

    private String raw(String name) throws Exception {
        return new String(Files.readAllBytes(new File(dir.getRoot(), name).toPath()), StandardCharsets.UTF_8);
    }

    private List<String> reload() {
        log.clear();
        Problems p = new Problems("en_en");
        loot.load(p);
        return p.list();
    }

    @Test
    public void aLineThatIsNoMapStaysInItsPlace() throws Exception {
        write("loot.yml", LOOT.replace("    - {money: 7", "    - DIAMOND\n    - {money: 7"));
        assertTrue(reload().toString().contains("'DIAMOND' is no line like"));
        assertTrue(loot.set("gold", loot.get("gold").entries.get(1), "weight", 9L));
        assertTrue(loot.addMoney("gold", 9, 9));
        flush();
        List<?> now = disk("loot.yml").getList("tables.gold.entries");
        assertEquals("[{money=5, weight=1}, DIAMOND, {money=7, weight=9}, {money=9, weight=10}]", now.toString());
        assertEquals(3, loot.get("gold").entries.size());
    }

    @Test
    public void oneLineOfLootNeedsNoDash() throws Exception {
        write("loot.yml", "tables:\n  gold:\n    entries:\n      money: 5\n      weight: 3\n");
        assertEquals("[]", reload().toString());
        assertEquals("5.0", String.valueOf(loot.get("gold").entries.get(0).money[0]));
        assertTrue(loot.addMoney("gold", 9, 9));
        flush();
        assertEquals("[{money=5, weight=3}, {money=9, weight=10}]", disk("loot.yml").getList("tables.gold.entries").toString());
    }

    @Test
    public void aListThatIsNoListIsNotReplaced() throws Exception {
        write("loot.yml", LOOT + "  bad: DIAMOND\n");
        assertTrue(reload().toString().contains("loot.yml, bad: is no list"));
        assertFalse(loot.addMoney("bad", 9, 9));
        assertTrue(loot.addMoney("gold", 9, 9));
        flush();
        assertEquals("DIAMOND", disk("loot.yml").getString("tables.bad"));
    }

    /** A directory in the place of the file: it is there and cannot be read. */
    private void unreadable(String name, boolean on) {
        File f = new File(dir.getRoot(), name);
        File away = new File(dir.getRoot(), name + ".away");
        assertTrue(on ? f.renameTo(away) && f.mkdir() : f.delete() && away.renameTo(f));
    }

    @Test
    public void aReadErrorInTheReloadKeepsWhatIsKnown() throws Exception {
        unreadable("items.yml", true);
        items.load();
        assertEquals("[old]", items.names().toString());
        unreadable("items.yml", false);
        items.put("neu", "b");
        flush();
        assertEquals("a", disk("items.yml").getString("items.old"));
        assertEquals("b", disk("items.yml").getString("items.neu"));
        assertTrue(log.toString(), log.toString().contains("Could not read items.yml"));
    }

    @Test
    public void aFileThatCannotBeReadIsNotWrittenOver() throws Exception {
        items.put("one", "1");
        unreadable("items.yml", true);
        flush();
        assertTrue(new File(dir.getRoot(), "items.yml").isDirectory());
        assertTrue(log.toString(), log.toString().contains("not saved yet"));
        unreadable("items.yml", false);
        write("items.yml", "items:\n  old: a\n  hand: c\n"); // and an edit before the next try
        items.load();
        flush();
        assertEquals("[hand, old, one]", disk("items.yml").getConfigurationSection("items").getKeys(false).stream().sorted().collect(java.util.stream.Collectors.toList()).toString());
    }

    @Test
    public void afterAFailedWriteNothingIsLostAndNothingComesTwice() throws Exception {
        File tmp = new File(dir.getRoot(), "loot.yml.tmp");
        assertTrue(tmp.mkdir()); // the write fails
        assertTrue(loot.addMoney("gold", 11, 11));
        flush();
        assertEquals(LOOT, raw("loot.yml"));
        assertTrue(log.toString(), log.toString().contains("not saved yet"));
        write("loot.yml", LOOT.replace("money: 5", "money: 6")); // the write of the merged version fails too
        assertTrue(loot.addMoney("gold", 12, 12));
        flush();
        assertTrue(tmp.delete());
        assertTrue(loot.addMoney("gold", 13, 13));
        flush();
        assertEquals("[{money=6, weight=1}, {money=7, weight=2}, {money=11, weight=10}, {money=12, weight=10}, {money=13, weight=10}]",
                disk("loot.yml").getList("tables.gold.entries").toString());
        assertEquals(5, loot.get("gold").entries.size());
        loot.load(new Problems("en_en"));
        flush();
        assertEquals(5, disk("loot.yml").getList("tables.gold.entries").size());
    }

    @Test
    public void aFileInAnotherEncodingIsCopiedByteForByte() throws Exception {
        byte[] ansi = LOOT.replace("Gold", "\u0417\u043e\u043b\u043e\u0442\u043e").getBytes("windows-1251");
        Files.write(new File(dir.getRoot(), "loot.yml").toPath(), ansi);
        assertTrue(loot.addMoney("gold", 9, 9));
        flush();
        assertEquals(1, copies().length);
        org.junit.Assert.assertArrayEquals(ansi, Files.readAllBytes(copies()[0].toPath()));
        assertEquals("Gold", disk("loot.yml").getString("tables.gold.name"));
        assertTrue(log.toString(), log.toString().contains("save it as UTF-8"));
    }

    @Test
    public void aReloadSaysWhichChangeDidNotFit() throws Exception {
        assertTrue(loot.remove("gold", loot.get("gold").entries.get(0)));
        write("loot.yml", LOOT.replace("money: 5", "money: 6"));
        reload();
        flush();
        assertTrue(log.toString(), log.toString().contains("1 change(s) made in the game do not fit"));
        assertEquals(2, loot.get("gold").entries.size());
        assertEquals(6, disk("loot.yml").getMapList("tables.gold.entries").get(0).get("money"));
    }

    @Test
    public void deletingItemsAndAReloadClearsThem() throws Exception {
        assertTrue(new File(dir.getRoot(), "items.yml").delete());
        items.load();
        assertEquals("[]", items.names().toString());
        items.put("neu", "b");
        flush();
        assertEquals("items:\n  neu: b\n", raw("items.yml"));
    }

    @Test
    public void whatIsWrittenInThePlaceOfTheItemsStays() throws Exception {
        write("items.yml", "items: my note\n");
        items.load();
        items.put("neu", "b");
        flush();
        assertTrue(raw("items.yml"), raw("items.yml").contains("my note") && raw("items.yml").contains("neu: b"));
    }
}
