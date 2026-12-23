package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StepParserTest {

    private final List<String> problems = new ArrayList<>();
    private final StepParser parser = new StepParser(problems::add);

    private Step one(Object node) {
        List<Step> steps = parser.list(node, "test");
        assertEquals(1, steps.size());
        return steps.get(0);
    }

    @Test
    public void shortLineWithModifiers() {
        Step s = one("potion strength 2 10s | chance 50% | if permission rain.vip | if !world nether | to nearby 7 | delay 1s | limit 3");
        assertEquals("potion", s.name);
        assertEquals("strength", s.args.str(null, 0, "type", ""));
        assertEquals(200, s.args.ticks(null, 2, "time", 0));
        assertEquals("50", s.chance);
        assertEquals(2, s.checks.size());
        assertEquals("permission", s.checks.get(0).name);
        assertTrue(s.checks.get(1).not);
        assertEquals("nearby", s.to);
        assertEquals(7, s.radius, 0);
        assertEquals(20, s.delay);
        assertEquals(3, s.limit);
        assertTrue(problems.toString(), problems.isEmpty());
    }

    @Test
    public void barInsideTextStays() {
        assertEquals("&aone | two", one("message: &aone | two").args.text(null));
        Step s = one("message one | two | chance 10");
        assertEquals("one | two", s.args.text(null));
        assertEquals("10", s.chance);
    }

    @Test
    public void namedAndQuotedArguments() {
        Step s = one("title \"&6Hello there\" subtitle=\"more words\" stay=3s");
        assertEquals("&6Hello there", s.args.str(null, 0, "title", ""));
        assertEquals("more words", s.args.str(null, 1, "subtitle", ""));
        assertEquals(60, s.args.ticks(null, -1, "stay", 0));
    }

    @Test
    public void longFormWithElseAndGroup() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("do", Arrays.asList("heal 2", "feed 3"));
        m.put("pick", 1);
        m.put("if", "health < 10");
        m.put("else", "message no");
        Step s = one(m);
        assertNull(s.name);
        assertEquals(2, s.children.size());
        assertEquals(1, s.pick);
        assertEquals("message", s.otherwise.get(0).name);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("do", "potion");
        p.put("type", "speed");
        p.put("time", "4s");
        assertEquals(80, one(p).args.ticks(null, 2, "time", 0));
    }

    @Test
    public void mistakesAreReported() {
        assertTrue(parser.list(new LinkedHashMap<>(java.util.Collections.singletonMap("chance", 5)), "x").isEmpty());
        one("heal 1 | to everybody");
        one("heal 1 | chance often");
        assertEquals(3, problems.size());
    }

    @Test
    public void numbers() {
        assertEquals(100, Times.ticks("5", 0));
        assertEquals(15, Times.ticks("15t", 0));
        assertEquals(30, Times.ticks("1.5s", 0));
        assertEquals(7, Times.ticks("soon", 7));
        for (int i = 0; i < 200; i++) {
            double v = Ranges.roll("-2-3", 99);
            assertTrue(v >= -2 && v <= 3 && v == Math.rint(v));
        }
        assertFalse(Ranges.valid("a lot"));
        assertEquals(2.5, new Conf(java.util.Collections.<String, Object>singletonMap("a", 2.5)).num("a", 0), 0);
        assertTrue(ActionArgs.compare("9", "<", "10"));
        assertTrue(ActionArgs.compare("VIP", "==", "vip"));
        assertFalse(ActionArgs.compare("vip", "<", "10"));
    }

    @Test
    public void pickGoesByWeight() {
        Map<String, Object> group = new LinkedHashMap<>();
        Map<String, Object> rare = new LinkedHashMap<>();
        rare.put("weight", 9);
        rare.put("do", Arrays.asList("heal 2"));
        group.put("do", Arrays.asList(rare, "feed 1", "money 5 | weight 0"));
        group.put("pick", 1);
        Step s = one(group);
        assertTrue(problems.toString(), problems.isEmpty());
        int groups = 0;
        for (int i = 0; i < 5000; i++) {
            List<Step> picked = Actions.pick(s.children, 1);
            assertEquals(1, picked.size());
            assertFalse("money".equals(picked.get(0).name));
            groups += picked.get(0).children != null ? 1 : 0;
        }
        assertTrue("" + groups, groups > 4300 && groups < 4700);
        assertEquals(2, Actions.pick(s.children, 3).size());
    }
}
