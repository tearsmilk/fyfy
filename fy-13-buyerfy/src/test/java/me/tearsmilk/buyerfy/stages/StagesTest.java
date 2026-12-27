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
        assertEquals(30, r.percent(3), 0);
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
}
