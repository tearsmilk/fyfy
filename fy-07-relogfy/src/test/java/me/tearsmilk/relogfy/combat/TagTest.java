package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.api.TagCause;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TagTest {

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();

    @Test
    public void freeOnlyWhenTheLastOpponentIsGone() {
        Tag tag = new Tag(UUID.randomUUID(), "me");
        tag.hit(a, "A", TagCause.MELEE, 20);
        tag.hit(b, "B", TagCause.TNT, 20);
        assertEquals("B", tag.opponentName());
        assertEquals(2, tag.opponents());
        assertFalse(tag.drop(a));
        assertTrue(tag.drop(b));
        assertFalse("a stranger does not end the fight", tag.drop(UUID.randomUUID()));
    }

    @Test
    public void anotherOpponentTakesThePlaceOfADeadOne() {
        Tag tag = new Tag(UUID.randomUUID(), "me");
        tag.hit(a, "A", TagCause.MELEE, 20);
        tag.hit(b, "B", TagCause.TNT, 20);
        tag.drop(b);
        assertEquals(a, tag.opponent());
        assertEquals("A", tag.opponentName());
        assertEquals(TagCause.MELEE, tag.cause());
        assertTrue(tag.drop(a));
        assertEquals("the last one is still known when the fight ends", a, tag.opponent());
    }

    @Test
    public void anOldOpponentIsForgottenInAFightWithAMob() throws InterruptedException {
        Tag tag = new Tag(UUID.randomUUID(), "me");
        tag.hit(a, "A", TagCause.MELEE, 1);
        Tag left = tag.copy();
        tag.hit(null, null, TagCause.MOB, 20);
        assertEquals(a, tag.opponent());
        Thread.sleep(1050L);
        assertNull(tag.opponent());
        assertEquals("what was true when he left stays true", a, left.opponent());
        assertEquals(a, left.copy().opponent());
    }

    @Test
    public void mobDoesNotReplaceAPlayer() {
        Tag tag = new Tag(UUID.randomUUID(), "me");
        tag.hit(null, null, TagCause.MOB, 5);
        assertNull(tag.opponent());
        tag.hit(a, "A", TagCause.MELEE, 20);
        tag.hit(null, null, TagCause.MOB, 20);
        assertEquals(a, tag.opponent());
        assertEquals(TagCause.MELEE, tag.cause());
    }

    @Test
    public void aShorterHitDoesNotCutTheTime() {
        Tag tag = new Tag(UUID.randomUUID(), "me");
        tag.hit(a, "A", TagCause.MELEE, 20);
        tag.hit(a, "A", TagCause.MELEE, 3);
        assertTrue(tag.secondsLeft() > 15);
    }

    @Test
    public void commandsAreNormalised() {
        assertEquals("home base", Restrictions.clean("/Essentials:HOME   Base"));
        assertEquals("spawn", Restrictions.clean("/ spawn "));
        assertEquals("msg a:b", Restrictions.clean("/msg a:b"));
    }
}
