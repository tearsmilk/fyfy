package me.tearsmilk.yumi.core;

import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RightsTest {

    static final Function<String, Map<String, Boolean>> NONE = n -> null;

    static Groups groups(String yaml) {
        try {
            GroupFile.Read r = GroupFile.parse("groups:\n" + yaml, NONE);
            assertEquals(Collections.emptyList(), r.problems);
            return r.groups;
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
    }

    static final Groups ALL = groups("  default: {permissions: [base.use, a.x]}\n"
            + "  low: {weight: 10, permissions: [low.one, 'shop.*', '-shop.free']}\n"
            + "  mid: {weight: 20, permissions: ['-low.one', mid.one]}\n"
            + "  alone: {weight: 30, inherit: false, permissions: [alone.one]}\n"
            + "  child: {weight: 40, inherit: false, parents: [mid], permissions: ['shop.free']}\n"
            + "  high: {weight: 50, permissions: ['*', '-stop.this']}\n");

    static Rights of(Person p) {
        return Rights.of(p, ALL, 1000, NONE);
    }

    @Test
    public void inheritance() {
        Rights mid = of(Person.NOBODY.with("mid", 0));
        assertEquals("mid", mid.primary.id);
        assertTrue(mid.check("mid.one"));
        assertFalse("the higher one decides", mid.check("low.one"));
        assertTrue(mid.check("base.use"));
        assertTrue(mid.check("shop.buy.all"));
        assertFalse("exact before a star", mid.check("shop.free"));
        assertNull(mid.check("shop"));
        assertNull(mid.check("other"));

        Rights alone = of(Person.NOBODY.with("alone", 0));
        assertNull(alone.check("mid.one"));
        assertTrue("default is for everybody", alone.check("base.use"));

        Rights child = of(Person.NOBODY.with("child", 0));
        assertTrue(child.check("mid.one"));
        assertNull("mid inherits, so low comes along, but not alone", child.check("alone.one"));
        assertTrue(child.check("shop.free"));
        assertTrue(child.check("shop.x"));

        assertEquals("mid default", ALL.line("mid").stream().map(g -> g.id).filter(g -> !g.equals("low")).collect(Collectors.joining(" ")));
        assertEquals("default", of(Person.NOBODY).primary.id);
    }

    @Test
    public void everything() {
        Rights high = of(Person.NOBODY.with("high", 0));
        assertTrue(high.check("never.heard.of"));
        assertTrue(high.check("*"));
        assertFalse(high.check("stop.this"));
        assertTrue("the highest level that says something", high.check("shop.free"));
        Rights own = of(Person.NOBODY.with("*", true, 0));
        assertTrue(own.check("stop.this"));
        assertTrue(own.check("shop.free"));
    }

    @Test
    public void ownFirstAndTimes() {
        Person p = Person.NOBODY.with("high", 2000).with("low", 0).with("shop.free", true, 1500).with("a.*", false, 0);
        Rights now = of(p);
        assertEquals("high", now.primary.id);
        assertEquals(1500, now.until);
        assertTrue(now.check("shop.free"));
        assertFalse("own star before the exact one of default", now.check("a.x"));
        Rights later = Rights.of(p, ALL, 1500, NONE);
        assertTrue("the star of high", later.check("shop.free"));
        Rights last = Rights.of(p, ALL, 2000, NONE);
        assertEquals("low", last.primary.id);
        assertFalse(last.check("shop.free"));
        assertEquals(Long.MAX_VALUE, last.until);
        assertEquals("a deleted group is not there", "default", of(Person.NOBODY.with("gone", 0)).primary.id);
    }

    @Test
    public void childrenOfPlugins() {
        Map<String, Map<String, Boolean>> known = new HashMap<>();
        Map<String, Boolean> admin = new HashMap<>();
        admin.put("Plug.Use", true);
        admin.put("plug.off", false);
        admin.put("plug.admin", true);
        known.put("plug.admin", admin);
        Rights r = Rights.of(Person.NOBODY.with("plug.admin", true, 0), ALL, 0, known::get);
        assertTrue(r.check("plug.use"));
        assertFalse(r.check("plug.off"));
        Rights no = Rights.of(Person.NOBODY.with("plug.admin", false, 0).with("plug.use", true, 0), ALL, 0, known::get);
        assertTrue("written by itself", no.check("plug.use"));
        assertTrue(no.check("plug.off"));
    }

    @Test
    public void circles() {
        Groups g = groups("  a: {weight: 1, inherit: false, parents: [b], permissions: [x]}\n  b: {weight: 2, inherit: false, parents: [a], permissions: [y]}\n");
        assertEquals("a b default", g.line("a").stream().map(o -> o.id).collect(Collectors.joining(" ")));
        assertEquals("b a default", g.line("b").stream().map(o -> o.id).collect(Collectors.joining(" ")));
    }

    @Test
    public void whatIsAPermission() {
        for (String ok : new String[] {"*", "a.*", "a.b-c_d", "a"}) {
            assertTrue(ok, Nodes.valid(ok));
        }
        for (String no : new String[] {"", "a b", "a;b", "a=b", "a@b", "**", "a*", "a.*.b", "-a", "a\tb", ".*x"}) {
            assertFalse(no, Nodes.valid(no));
        }
    }
}
