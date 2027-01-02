package me.tearsmilk.buyerfy.stages;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StagesTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private final List<String> warnings = new ArrayList<>();
    private final StageRules.Category fish = new StageRules.Category("fishing", "fish", Arrays.asList("COD", "salmon"));
    private final List<StageBook.Stage> list = Arrays.asList(new StageBook.Stage(100, null), new StageBook.Stage(50, fish), new StageBook.Stage(30, null));

    private StageBook open() throws Exception {
        return new StageBook(new File(dir.getRoot(), "stages.log"), warnings::add);
    }

    @Test
    public void theBundledFileIsGoodAndTheSnakeFillsTheMenu() throws Exception {
        StageRules r = new StageRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/stages.yml")));
        assertEquals(new ArrayList<String>(), r.problems);
        assertEquals(29, r.stages.size());
        assertEquals(29, r.rewards.size());
        for (int i = 1; i < r.stages.size(); i++) {
            assertTrue("rising sums at " + (i + 1), r.stages.get(i).sum > r.stages.get(i - 1).sum);
        }
        assertNotNull(r.stages.get(7).category);
        assertEquals(15, r.percent(3), 0);
        Set<Integer> slots = new HashSet<>();
        for (int i = 0; i < 29; i++) {
            slots.add(StageRules.slot(i));
        }
        assertEquals(29, slots.size());
        assertEquals(9, StageRules.slot(0));
        assertEquals(17, StageRules.slot(8));
        assertEquals(26, StageRules.slot(9));
        assertEquals(35, StageRules.slot(10));
        assertEquals(27, StageRules.slot(18));
        assertEquals(36, StageRules.slot(19));
        assertEquals(45, StageRules.slot(20));
        assertEquals(53, StageRules.slot(28));
        StageRules.Reward last = r.rewards.get(28).get(1);
        assertEquals(3, last.level);
        assertEquals(1000, last.stacks);
    }

    @Test
    public void oneAfterTheOtherCountingFromWhenItBecameActive() throws Exception {
        StageBook b = open();
        assertEquals(-1, b.earned(A, list, "STONE", "STONE", 60));
        assertEquals("the rest of a sale does not go into the next stage", 0, b.earned(A, list, "STONE", "STONE", 500));
        assertEquals(1, b.state(A).done);
        assertEquals(0, b.state(A).progress, 0);
        assertEquals("stage 2 only takes fish", -1, b.earned(A, list, "STONE", "STONE", 999));
        assertEquals(0, b.state(A).progress, 0);
        assertEquals(-1, b.earned(A, list, "COD", null, 20));
        assertEquals(1, b.earned(A, list, "PAPER", "SALMON", 40));
        assertEquals(2, b.earned(A, list, "X", null, 30));
        assertEquals("all done", -1, b.earned(A, list, "X", null, 1000));
        assertEquals(3, b.state(A).done);
        assertEquals(0, b.state(B).done);
    }

    @Test
    public void aRewardOnceOnlyForFinishedStages() throws Exception {
        StageBook b = open();
        assertFalse("not finished", b.claim(A, 0));
        b.earned(A, list, "X", null, 100);
        assertTrue(b.claim(A, 0));
        assertFalse("only once", b.claim(A, 0));
        assertFalse(b.claim(A, 1));
        b.given(A, 0);
        assertTrue(b.state(A).claimed(0));
    }

    @Test
    public void killedBetweenDoneAndClaimAndDuringTheHandout() throws Exception {
        StageBook b = open();
        b.earned(A, list, "X", null, 100);
        b.earned(B, list, "X", null, 100);
        assertTrue(b.claim(B, 0)); // B: the server dies while the reward is handed out
        // no close: as after kill -9
        StageBook again = open();
        assertEquals(1, again.state(A).done);
        assertTrue("A can still take his reward", again.claim(A, 0));
        assertFalse("B never gets it twice", again.claim(B, 0));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains(B.toString()));
    }

    @Test
    public void multipliersAreUsedUpAndPerksAddUp() throws Exception {
        StageBook b = open();
        b.addBuff(A, 1, "", 64 * 2);
        b.addBuff(A, 2, "ores", 64);
        assertEquals(2, b.best(A, "ores").level);
        assertEquals(1, b.best(A, "farm").level);
        assertEquals(1, b.best(A, null).level);
        b.consume(A, "ores", 40);
        assertEquals(24, b.best(A, "ores").items);
        b.consume(A, "ores", 100);
        assertEquals("used up: the next best counts", 1, b.best(A, "ores").level);
        b.consume(A, null, 128);
        assertNull(b.best(A, null));
        b.addPerks(A, 640, 1, 0);
        b.addPerks(A, 640, 0, 1);
        StageBook again = open();
        assertEquals(1280, again.perks(A).limit);
        assertEquals(1, again.perks(A).trade);
        assertEquals(1, again.perks(A).offers);
        assertTrue(again.buffs(A).isEmpty());
        again.addBuff(A, 3, "", 64);
        assertTrue(again.move(A, B));
        StageBook third = open();
        assertEquals(1280, third.perks(B).limit);
        assertEquals(3, third.best(B, null).level);
        assertEquals(0, third.perks(A).limit);
        third.reset(B);
        assertEquals(0, open().perks(B).limit);
        assertNull(open().best(B, null));
    }

    @Test
    public void aMultiplierOnlyForTheItemsItHasLeft() throws Exception {
        StageRules r = new StageRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/stages.yml")));
        StageBook b = open();
        b.addBuff(A, 3, "", 1);      // +30%, one item left
        b.addBuff(A, 1, "", 640);    // +10%, ten stacks
        List<StageBook.Buff> order = b.order(A, null);
        assertEquals(3, order.get(0).level);
        // 30 stacks: 1 item at 1.15, 640 at 1.05, the rest at 1.0
        double avg = Stages.split(order, r, true, 1920, 1.0);
        assertEquals((1 * 1.15 + 640 * 1.05 + 1279 * 1.0) / 1920, avg, 1e-12);
        assertEquals("one piece: the best one", 1.15, Stages.split(order, r, true, 1, 1.0), 1e-12);
        assertEquals("with a rank of 2 that multiplies", 2.3, Stages.split(order, r, true, 1, 2.0), 1e-12);
        assertEquals("highest counts: 1.15 is below the rank", 2.0, Stages.split(order, r, false, 1, 2.0), 1e-12);
        b.consume(A, null, 1920);
        assertTrue("each used up by what it priced", b.buffs(A).isEmpty());
        b.addBuff(A, 2, "ores", 10);
        b.addBuff(A, 1, "", 100);
        b.consume(A, "ores", 30);
        assertEquals(1, b.buffs(A).size());
        assertEquals(80, b.best(A, null).items);
    }

    @Test
    public void categoriesMultiplyEachOtherAndGrantsSettle() throws Exception {
        StageRules r = new StageRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/stages.yml")));
        StageBook b = open();
        b.addBuff(A, 3, "", 10);        // everything +15% for 10
        b.addBuff(A, 1, "ores", 30);    // ores +5% for 30
        b.addBuff(A, 2, "ores", 5);     // ores +10% for 5 (better: first)
        List<List<StageBook.Buff>> per = Arrays.asList(b.only(A, ""), b.only(A, "ores"));
        // pieces 1-5: 1.15*1.10, 6-10: 1.15*1.05, 11-35: 1.00*1.05, 36-40: 1
        double want = (5 * 1.15 * 1.10 + 5 * 1.15 * 1.05 + 25 * 1.05 + 5 * 1.0) / 40;
        assertEquals(want, Stages.average(per, r, true, 40, 1.0), 1e-12);
        b.consumeAll(A, Arrays.asList("ores"), 40);
        assertTrue("all used up in both categories", b.buffs(A).isEmpty());
        b.grant(A, 2, "", 64, "random", 77);
        assertEquals(64, b.left(A, "random"));
        assertEquals(Arrays.asList(77L), b.pending());
        StageBook again = open(); // a crash before the payment was settled
        assertEquals(Arrays.asList(77L), again.pending());
        assertEquals(64, again.left(A, "random"));
        again.settled(77, false);
        assertEquals(0, again.left(A, "random"));
        again.grant(A, 1, "", 128, "day", 78);
        again.settled(78, true);
        again.close(); // one instance per file at a time, as on the server
        StageBook third = open();
        assertTrue(third.pending().isEmpty());
        assertEquals(128, third.left(A, "day"));
        assertEquals("sources are kept apart", 0, third.left(A, ""));
    }

    @Test
    public void theVolumePerkAndTheUpgradeOfAnOldFile() throws Exception {
        StageBook b = open();
        b.addPerks(A, 0, 0, 0, 16);
        b.addPerks(A, 640, 0, 0, 32);
        b.close();
        StageBook again = open();
        assertEquals(48, again.perks(A).volume);
        assertEquals(640, again.perks(A).limit);
        String now = new String(java.nio.file.Files.readAllBytes(new File("src/main/resources/stages.yml").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        String old = now;
        for (String[] u : Stages.UPGRADES) {
            old = old.replace(u[1], u[0]);
        }
        assertTrue(old.contains("20 аметистов") && !old.contains("volume-limit: 16}"));
        assertEquals(now, Stages.upgrade(old));
        assertTrue("nothing to do a second time", Stages.upgrade(now) == now);
        String own = old.replace("{text: \"20 аметистов\", amethysts: 20}", "{text: \"25 аметистов\", amethysts: 25}");
        String up = Stages.upgrade(own);
        assertTrue("his own stage 8 stays", up.contains("25 аметистов") && !up.contains("volume-limit: 16}"));
        assertTrue("the untouched stage 18 gets its reward", up.contains("volume-limit: 32}"));
        StageRules r = new StageRules(YamlConfiguration.loadConfiguration(new File("src/main/resources/stages.yml")));
        assertEquals(16, r.rewards.get(7).get(0).volume);
        assertEquals(32, r.rewards.get(17).get(1).volume);
    }
}
