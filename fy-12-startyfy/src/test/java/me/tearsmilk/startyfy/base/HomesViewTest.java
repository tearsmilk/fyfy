package me.tearsmilk.startyfy.base;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HomesViewTest {

    private static String row(List<HomesView.Cell> cells) {
        StringBuilder b = new StringBuilder();
        for (HomesView.Cell c : cells) {
            b.append(c.slot).append(':').append(c.what).append(c.index).append(' ');
        }
        return b.toString().trim();
    }

    @Test
    public void doorThenChainHomesThenClaims() {
        // 7 homes and 3 claims, the case of the live test
        List<HomesView.Cell> cells = HomesView.layout(7, 3, 0);
        assertEquals(20, cells.size());
        for (int i = 0; i < cells.size(); i++) {
            HomesView.Cell c = cells.get(i);
            assertEquals(i, c.slot);
            boolean door = i % 2 == 0;
            boolean home = i < 14;
            HomesView.What want = home ? door ? HomesView.What.HOME : HomesView.What.HOME_CHAIN : door ? HomesView.What.CLAIM : HomesView.What.CLAIM_CHAIN;
            assertEquals("slot " + i, want, c.what);
            assertEquals("slot " + i, home ? i / 2 : i / 2 - 7, c.index);
        }
        assertEquals(1, HomesView.pages(7, 3));
    }

    @Test
    public void pagesKeepDoorWithItsChain() {
        assertEquals(1, HomesView.pages(0, 0));
        assertEquals(1, HomesView.pages(22, 0));
        assertEquals(2, HomesView.pages(22, 1));
        assertEquals(2, HomesView.pages(20, 24));
        assertEquals(3, HomesView.pages(20, 25));
        // 20 homes and 5 claims: page one ends with claim 1 in slots 42, 43; slot 44 stays empty
        List<HomesView.Cell> first = HomesView.layout(20, 5, 0);
        assertEquals(44, first.size());
        assertEquals("42:CLAIM1 43:CLAIM_CHAIN1", row(first.subList(42, 44)));
        assertEquals("38:HOME19 39:HOME_CHAIN19 40:CLAIM0 41:CLAIM_CHAIN0", row(first.subList(38, 42)));
        List<HomesView.Cell> second = HomesView.layout(20, 5, 1);
        assertEquals("0:CLAIM2 1:CLAIM_CHAIN2 2:CLAIM3 3:CLAIM_CHAIN3 4:CLAIM4 5:CLAIM_CHAIN4", row(second));
        assertTrue(HomesView.layout(20, 5, 2).isEmpty());
    }

    @Test
    public void switchToClaimsOnTheSecondPage() {
        // 30 homes: page two has homes 22..29, then the claims
        List<HomesView.Cell> second = HomesView.layout(30, 2, 1);
        assertEquals("14:HOME29 15:HOME_CHAIN29 16:CLAIM0 17:CLAIM_CHAIN0 18:CLAIM1 19:CLAIM_CHAIN1", row(second.subList(14, 20)));
        assertEquals("0:HOME22 1:HOME_CHAIN22", row(second.subList(0, 2)));
    }

    @Test
    public void everythingOnceAndOnlyInTheFiveLines() {
        for (int homes = 0; homes < 60; homes += 7) {
            for (int claims = 0; claims < 50; claims += 6) {
                Set<String> seen = new HashSet<>();
                for (int page = 0; page < HomesView.pages(homes, claims); page++) {
                    for (HomesView.Cell c : HomesView.layout(homes, claims, page)) {
                        assertTrue(c.slot >= 0 && c.slot < 44);
                        assertTrue(seen.add(c.what + "#" + c.index));
                    }
                }
                assertEquals(2 * (homes + claims), seen.size());
            }
        }
    }
}
