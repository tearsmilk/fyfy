package me.tearsmilk.yumi.core;

import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Nobody can give himself or others more than he has. */
public class GuardTest {

    static Guard.Actor actor(Person p, boolean op) {
        Rights r = RightsTest.of(p);
        return new Guard.Actor() {
            @Override
            public boolean full() {
                return Boolean.TRUE.equals(r.check("yumi.admin.full"));
            }

            @Override
            public boolean operator() {
                return op;
            }

            @Override
            public boolean has(String node) {
                Boolean b = r.check(node);
                return b == null ? op : b;
            }

            @Override
            public Set<String> deniedBelow(String star) {
                Set<String> out = r.deniedBelow(star);
                if (op && "price.free".startsWith(star.substring(0, star.length() - 1))) {
                    out.add("price.free"); // not even for op
                }
                return out;
            }

            @Override
            public int weight() {
                return r.primary.weight;
            }
        };
    }

    private static final Guard.Actor MOD = actor(Person.NOBODY.with("mid", 0).with("yumi.admin", true, 0), false);
    private static final Guard.Actor OP = actor(Person.NOBODY, true);
    private static final Guard.Actor FULL = actor(Person.NOBODY.with("*", true, 0), false);

    private static String refused(Guard.Actor who, Person before, Person after) {
        return Guard.refused(who, RightsTest.of(before), RightsTest.of(after));
    }

    @Test
    public void starOnlyFromAbove() {
        Person me = Person.NOBODY;
        for (String node : new String[] {"*", "yumi.*", "yumi", "yumi.admin.full", "yumi.admin", "yumi.admin.*", "yumi.use"}) {
            assertNotNull(node, refused(OP, me, me.with(node, true, 0)));
            assertNotNull(node, refused(MOD, me, me.with(node, true, 0)));
            assertNotNull("also forbidding: " + node, refused(OP, me, me.with(node, false, 0)));
            assertNull(node, refused(FULL, me, me.with(node, true, 0)));
            assertNotNull("taking away: " + node, refused(OP, me.with(node, true, 0), me));
        }
        assertNotNull("a group with a star in it", refused(OP, me, me.with("high", 0)));
        assertNotNull("also for a second", refused(OP, me, me.with("high", 2000)));
        assertNull(refused(FULL, me, me.with("high", 0)));
    }

    @Test
    public void onlyWhatHeHas() {
        Person p = Person.NOBODY;
        assertNull(refused(MOD, p, p.with("mid.one", true, 0)));
        assertNotNull(refused(MOD, p, p.with("other.one", true, 0)));
        assertNull("he may forbid", refused(MOD, p, p.with("other.one", false, 0)));
        assertNotNull("but not lift what is forbidden to him too", refused(MOD, p.with("low.one", false, 0), p));
        assertNull(refused(MOD, p, p.with("shop.buy", true, 0)));
        assertNotNull("a star when something below is forbidden to him", refused(MOD, p, p.with("shop.*", true, 0)));
        assertNull("unless it stays forbidden", refused(MOD, p.with("shop.free", false, 0), p.with("shop.free", false, 0).with("shop.*", true, 0)));
        assertNotNull(refused(MOD, p, p.with("alone", 0)));
        assertNull(refused(MOD, p, p.with("mid", 0)));
        assertNull(refused(OP, p, p.with("some.thing", true, 0)));
        assertNotNull("price.free is not for op", refused(OP, p, p.with("price.*", true, 0)));
        // taking a group away can lift a ban as well: mid forbids low.one, low allows it
        assertNotNull(refused(MOD, p.with("mid", 0).with("low", 0), p.with("low", 0)));
    }

    @Test
    public void nobodyAbove() {
        assertFalse(Guard.above(MOD, RightsTest.of(Person.NOBODY.with("child", 0)), false));
        assertTrue(Guard.above(MOD, RightsTest.of(Person.NOBODY.with("mid", 0)), false));
        assertTrue(Guard.above(OP, RightsTest.of(Person.NOBODY.with("child", 0)), false));
        assertFalse("everything is above op", Guard.above(OP, RightsTest.of(Person.NOBODY.with("*", true, 0)), false));
        assertTrue(Guard.above(FULL, RightsTest.of(Person.NOBODY.with("*", true, 0)), false));
        assertFalse(Guard.above(MOD, 30));
        assertTrue(Guard.above(MOD, 20));
    }

    /** Somebody in mid must not take from those above what they inherit. */
    @Test
    public void whatIsBelowReachesUp() {
        String all = "  low: {weight: 10, permissions: [low.one%s]}\n  mid: {weight: 20}\n  top: {weight: 30, permissions: [top.one]}\n";
        Groups before = RightsTest.groups(String.format(all, ""));
        assertEquals("top", Guard.hurt(MOD, before, RightsTest.groups(String.format(all, ", '-x.y'"))));
        assertEquals("top", Guard.hurt(MOD, before, RightsTest.groups(String.format(all, "").replace("low.one", "low.two"))));
        assertNull("they may get more", Guard.hurt(MOD, before, RightsTest.groups(String.format(all, ", x.y"))));
        assertNull("top decides itself", Guard.hurt(MOD, before, RightsTest.groups(String.format(all, ", '-top.one'"))));
        assertNull(Guard.hurt(OP, before, RightsTest.groups(String.format(all, ", '-x.y'"))));
        assertNull(Guard.hurt(FULL, before, RightsTest.groups(String.format(all, ", '-x.y'"))));
    }

    @Test
    public void groupsAreNoWayAround() {
        Groups all = RightsTest.ALL;
        String same = "  default: {permissions: [base.use, a.x]}\n  low: {weight: 10, permissions: [low.one, 'shop.*', '-shop.free'%s]}\n  mid: {weight: %d, permissions: ['-low.one', mid.one]}\n"
                + "  alone: {weight: 30, inherit: false, parents: [%s], permissions: [alone.one]}\n  child: {weight: 40, inherit: false, parents: [mid], permissions: ['shop.free']}\n  high: {weight: 50, permissions: ['*', '-stop.this']}\n";
        assertNull(Guard.refused(OP, all, RightsTest.groups(String.format(same, "", 20, ""))));
        assertNotNull(Guard.refused(OP, all, RightsTest.groups(String.format(same, ", '*'", 20, ""))));
        assertNotNull("yumi through a group", Guard.refused(OP, all, RightsTest.groups(String.format(same, ", yumi.admin", 20, ""))));
        assertNotNull("a parent with a star", Guard.refused(OP, all, RightsTest.groups(String.format(same, "", 20, "high"))));
        assertNotNull("a weight that lets mid inherit the star", Guard.refused(OP, all, RightsTest.groups(String.format(same, "", 60, ""))));
        assertNull(Guard.refused(FULL, all, RightsTest.groups(String.format(same, ", '*'", 20, ""))));
        assertNull(Guard.refused(OP, all, RightsTest.groups(String.format(same, ", some.thing", 20, ""))));
        assertNotNull(Guard.refused(MOD, all, RightsTest.groups(String.format(same, ", some.thing", 20, ""))));
        assertNotNull(Guard.changed(all, RightsTest.groups(String.format(same, ", '*'", 20, ""))));
        assertNull(Guard.changed(all, RightsTest.groups(String.format(same, ", some.thing", 20, ""))));
        assertEquals("*", Guard.changed(RightsTest.of(Person.NOBODY), RightsTest.of(Person.NOBODY.with("*", true, 0))));
    }
}
