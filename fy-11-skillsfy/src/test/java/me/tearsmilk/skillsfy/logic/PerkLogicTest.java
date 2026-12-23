package me.tearsmilk.skillsfy.logic;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PerkLogicTest {

    @Test
    public void scaleReadsAllForms() {
        assertEquals(5, Scale.parse(5).at(3, 5), 0);
        assertEquals(8, Scale.parse(Arrays.asList(5, 8, 12)).at(2, 5), 0);
        assertEquals("the last one stays", 12, Scale.parse(Arrays.asList(5, 8, 12)).at(5, 5), 0);
        assertEquals(5, Scale.parse("5..25").at(1, 5), 0);
        assertEquals(15, Scale.parse("5..25").at(3, 5), 1e-9);
        assertEquals(25, Scale.parse("5..25").at(5, 5), 1e-9);
        assertEquals("one level only: the full strength", 25, Scale.parse("5..25").at(1, 1), 0);
        assertEquals(11, Scale.parse("5+3").at(3, 9), 0);
        assertEquals(20, Scale.parse("30 - 5").at(3, 9), 0);
        assertEquals(-4, Scale.parse("-4").at(1, 1), 0);
        assertEquals(-6, Scale.parse("-4-1").at(3, 3), 0);
        for (Object bad : new Object[] {"x", "", "1..x", Collections.emptyList(), "NaN", Double.POSITIVE_INFINITY, Arrays.asList(1, "b")}) {
            try {
                Scale.parse(bad);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("\""));
                continue;
            }
            fail("accepted: " + bad);
        }
        assertEquals("5", Scale.text(5.0));
        assertEquals("7.5", Scale.text(7.5));
        assertEquals("0.33", Scale.text(1 / 3D));
    }

    @Test
    public void matchKnowsPatternsAndGroups() {
        Map<String, List<String>> g = new HashMap<>();
        g.put("ores", Arrays.asList("*_ORE", "ANCIENT_DEBRIS"));
        g.put("rock", Arrays.asList("stone", "#ores", "!COAL_ORE"));
        Match m = Match.parse(Arrays.asList("#rock", "RAW_*"), g);
        assertTrue(m.test("STONE") && m.test("IRON_ORE") && m.test("ANCIENT_DEBRIS") && m.test("RAW_IRON_BLOCK"));
        assertFalse(m.test("COAL_ORE") || m.test("DIRT") || m.test("SMOOTH_STONE"));
        assertTrue(Match.parse(null, g).test("ANY"));
        assertTrue("only a ban: the rest fits", Match.parse("!DIRT", g).test("STONE"));
        assertFalse(Match.parse("!DIRT", g).test("DIRT"));
        assertTrue(Match.parse("*LOG*", g).test("STRIPPED_OAK_LOG"));
        try {
            Match.parse("#nothing", g);
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("nothing"));
            return;
        }
        fail("a group that does not exist");
    }

    @Test
    public void veinTakesOnlyWhatTouches() {
        Random r = new Random(4);
        for (int round = 0; round < 300; round++) {
            Set<List<Integer>> ore = new HashSet<>();
            for (int i = 0; i < 120; i++) {
                ore.add(Arrays.asList(r.nextInt(9) - 4, r.nextInt(9) - 4, r.nextInt(9) - 4));
            }
            int max = 1 + r.nextInt(80);
            boolean up = r.nextBoolean();
            List<int[]> got = Chain.vein((x, y, z) -> ore.contains(Arrays.asList(x, y, z)), max, 4, up);
            Set<List<Integer>> before = new HashSet<>(Collections.singleton(Arrays.asList(0, 0, 0)));
            assertTrue(got.size() <= max);
            for (int[] b : got) {
                List<Integer> at = Arrays.asList(b[0], b[1], b[2]);
                assertTrue("is ore", ore.contains(at));
                assertTrue("touches one that fell before", before.stream().anyMatch(o -> Math.abs(o.get(0) - b[0]) <= 1
                        && Math.abs(o.get(1) - b[1]) <= 1 && Math.abs(o.get(2) - b[2]) <= 1));
                assertTrue("once, and not the first block", before.add(at));
                assertTrue(!up || b[1] >= 0);
            }
        }
    }

    @Test
    public void squareLiesAcrossTheLook() {
        List<int[]> wall = Chain.square((x, y, z) -> true, 1, 99, 1, 0, 0);
        assertEquals(8, wall.size());
        assertTrue(wall.stream().allMatch(b -> b[0] == 0));
        assertTrue(Chain.square((x, y, z) -> true, 2, 99, 0, -1, 0).stream().allMatch(b -> b[1] == 0));
        assertEquals(24, Chain.square((x, y, z) -> true, 2, 99, 0, 0, 1).size());
        assertEquals("a limit", 5, Chain.square((x, y, z) -> true, 2, 5, 0, 0, 1).size());
        assertEquals(3, Chain.line((x, y, z) -> z > -4, 9, 0, 0, -1).size());
    }

    @Test
    public void energyAndCooldown() {
        Pool p = new Pool(10, 0);
        assertFalse(p.spend(11, 100, 0, 0));
        assertEquals("nothing was taken", 10, p.energy(100, 0, 0), 0);
        assertTrue(p.spend(30, 100, 2, 10_000));
        assertEquals(0, p.energy(100, 2, 10_000), 1e-9);
        assertEquals("not over the limit", 100, p.energy(100, 2, 10_000_000), 0);
        assertEquals("a smaller limit cuts", 50, p.energy(50, 2, 10_000_000), 0);
        assertEquals("a clock that goes back gives nothing", 50, p.energy(60, 2, 5), 0);
        p.cooldown("a", 5000, 1000);
        assertEquals(5000, p.wait("a", 1000));
        p.hurry(2000);
        assertEquals(2000, p.wait("a", 2000));
        assertEquals(0, p.wait("a", 4000));
        assertEquals(0, p.wait("b", 0));
        p.run("a", 3000, 0);
        assertEquals(1, p.left("a", 2999));
        assertEquals(0, p.left("a", 3000));
    }

    private static Tree.Node node(String id, int max, int level, String cost, Object... requires) {
        Map<String, Integer> r = new LinkedHashMap<>();
        for (int i = 0; i < requires.length; i += 2) {
            r.put((String) requires[i], (Integer) requires[i + 1]);
        }
        return new Tree.Node(id, "s", max, level, 5, Scale.parse(cost), r);
    }

    @Test
    public void treeSaysWhatIsMissing() {
        Tree.Node b = node("b", 3, 10, "1+1", "a", 2);
        Map<String, Integer> taken = new HashMap<>();
        Tree.View v = Tree.view(b, taken, 9, 0);
        assertEquals(Tree.State.LOCKED, v.state);
        assertEquals(10, v.needLevel);
        assertEquals(1, v.needPoints);
        assertEquals(Collections.singletonMap("a", 2), v.needPerks);
        taken.put("a", 2);
        assertEquals(Tree.State.CAN, Tree.view(b, taken, 10, 1).state);
        taken.put("b", 1);
        v = Tree.view(b, taken, 14, 1);
        assertEquals(15, v.needLevel);
        assertEquals(1, v.needPoints);
        assertEquals(2, v.cost);
        taken.put("b", 3);
        assertEquals(Tree.State.FULL, Tree.view(b, taken, 0, 0).state);
        taken.put("b", 9);
        assertEquals("a perk made smaller in the file", Tree.State.FULL, Tree.view(b, taken, 0, 0).state);
    }

    @Test
    public void resetGivesBackWhatWasPaid() {
        Random r = new Random(8);
        Map<String, Tree.Node> all = new LinkedHashMap<>();
        for (int i = 0; i < 8; i++) {
            all.put("p" + i, node("p" + i, 1 + r.nextInt(5), 0, (1 + r.nextInt(3)) + "+" + r.nextInt(3)));
        }
        for (int round = 0; round < 200; round++) {
            int points = r.nextInt(60);
            int free = points;
            Map<String, Integer> taken = new HashMap<>();
            for (int i = 0; i < 40; i++) {
                Tree.Node n = all.get("p" + r.nextInt(8));
                Tree.View v = Tree.view(n, taken, 100, free);
                if (v.state == Tree.State.CAN) {
                    free -= v.cost;
                    taken.merge(n.id, 1, Integer::sum);
                }
            }
            assertTrue(free >= 0);
            taken.put("gone from the file", 3);
            assertEquals(points, free + Tree.spent(all, taken, "s"));
            assertEquals(0, Tree.spent(all, taken, "other"));
        }
    }

    @Test
    public void mistakesInTheTree() {
        Map<String, Tree.Node> all = new LinkedHashMap<>();
        for (Tree.Node n : Arrays.asList(node("a", 1, 0, "1", "c", 1), node("b", 1, 0, "1", "a", 1), node("c", 1, 0, "1", "b", 1),
                node("d", 1, 0, "1", "x", 1, "a", 2), node("e", 1, 0, "1", "a", 1))) {
            all.put(n.id, n);
        }
        String text = Tree.check(all).toString();
        assertEquals(text, 5, Tree.check(all).size()); // a, b, c in a circle; d twice; e is right
        assertFalse(text, text.contains("e:"));
    }

    @Test
    public void mixing() {
        assertEquals(15, Mix.more(10, 50), 1e-9);
        assertEquals(0, Mix.more(10, -150), 0);
        assertEquals(75, Mix.protect(50, 50, 80), 1e-9);
        assertEquals(80, Mix.protect(75, 50, 80), 1e-9);
        assertEquals(2, Mix.times(250, 0.5));
        assertEquals(3, Mix.times(250, 0.49));
        assertEquals(1, Mix.times(100, 0));
        assertEquals(0, Mix.times(-5, 0));
    }
}
