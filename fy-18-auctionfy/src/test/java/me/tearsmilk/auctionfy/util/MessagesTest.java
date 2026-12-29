package me.tearsmilk.auctionfy.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MessagesTest {

    @Test
    public void words() {
        StringBuilder b = new StringBuilder();
        for (int n : new int[] {0, 1, 2, 4, 5, 11, 12, 14, 21, 22, 25, 101, 111}) {
            b.append(Messages.plurals("{n|а|б|в}", "n", String.valueOf(n)));
        }
        assertEquals("вабб" + "вввв" + "абв" + "ав", b.toString());
        assertEquals("1 block, 21 blocks", Messages.plurals("1 {n|block|blocks|blocks}", "n", "1") + ", " + Messages.plurals("21 {n|block|blocks|blocks}", "n", "21"));
        assertEquals("spaces between thousands", "б", Messages.plurals("{n|а|б|в}", "n", "12 892"));
        assertEquals("a {player} | b", Messages.plurals("a {player} | b", "player", "x"));
        assertEquals("no number: the last one", "в", Messages.plurals("{n|а|б|в}", "n", "$1"));
    }
}
