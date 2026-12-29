package me.tearsmilk.auctionfy.bids;

import me.tearsmilk.auctionfy.core.Lot;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LadderTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(1, 2);
    private static final UUID C = new UUID(1, 3);
    private static final long MOST = 1_000_000_000;

    private static Lot lot(long start, long step, Lot.Rung... ladder) {
        return new Lot(1, true, "one", false, A, "Seller", new byte[] {1}, 1, true, start, step, List.of(ladder), 0, 1, 1);
    }

    @Test
    public void theSnake() {
        assertEquals(21, Ladder.SNAKE.size());
        assertEquals(21, new HashSet<>(Ladder.SNAKE).size());
        assertEquals(List.of(18, 19, 28, 37, 46, 47, 48, 39, 30, 21, 22, 23, 32, 41, 50, 51, 52, 43, 34, 25, 26), Ladder.SNAKE);
        for (int i = 1; i < Ladder.SNAKE.size(); i++) { // every cell touches the one before
            int a = Ladder.SNAKE.get(i - 1);
            int b = Ladder.SNAKE.get(i);
            assertEquals("cells " + a + " and " + b, 1, Math.abs(a / 9 - b / 9) + Math.abs(a % 9 - b % 9));
        }
    }

    @Test
    public void cellsAreTheStartAndSteps() {
        Lot l = lot(50_000_000, 4_500_000);
        List<Ladder.Cell> cells = Ladder.cells(l, MOST, Ladder.SNAKE);
        assertEquals(50_000_000, cells.get(0).sum());
        assertEquals(54_500_000, cells.get(1).sum());
        assertEquals("the example of the owner", 140_000_000, cells.get(20).sum());
        assertEquals(18, cells.get(0).slot());
        assertEquals(26, cells.get(20).slot());
        cells.forEach(c -> assertEquals(Ladder.State.FREE, c.state()));
    }

    @Test
    public void skippedCellsAreHis() {
        // B bids on cell 0, then C clicks cell 4: 1..4 are C's
        Lot l = lot(1000, 100, new Lot.Rung(B, "B", 0), new Lot.Rung(C, "C", 4));
        List<Ladder.Cell> cells = Ladder.cells(l, MOST, Ladder.SNAKE);
        assertEquals("B", cells.get(0).owner().name());
        for (int i = 1; i <= 4; i++) {
            assertEquals(Ladder.State.TAKEN, cells.get(i).state());
            assertEquals("C", cells.get(i).owner().name());
        }
        assertEquals(Ladder.State.FREE, cells.get(5).state());
        assertNull(cells.get(5).owner());
        assertEquals(1400, l.now());
        assertEquals(1500, cells.get(5).sum());
        assertEquals("he pays what is new on top", 200, l.price(C, 6));
        assertEquals(1600, l.price(B, 6));
    }

    @Test
    public void whenAllAreTakenTheNextOnesCome() {
        Lot l = lot(10, 1, new Lot.Rung(B, "B", 20));
        assertEquals(21, l.free());
        assertEquals(21, Ladder.first(l.free(), 21));
        assertEquals(2, Ladder.part(l.free(), 21));
        List<Ladder.Cell> cells = Ladder.cells(l, MOST, Ladder.SNAKE);
        assertEquals(21, cells.get(0).index());
        assertEquals(31, cells.get(0).sum());
        assertEquals(18, cells.get(0).slot());
        cells.forEach(c -> assertEquals(Ladder.State.FREE, c.state()));

        Lot half = lot(10, 1, new Lot.Rung(B, "B", 20), new Lot.Rung(C, "C", 30));
        cells = Ladder.cells(half, MOST, Ladder.SNAKE);
        assertEquals("the part has what was taken in it", "C", cells.get(9).owner().name());
        assertEquals(Ladder.State.FREE, cells.get(10).state());
        assertEquals(41, cells.get(10).sum());
        assertEquals(1, Ladder.part(20, 21));
        assertEquals(0, Ladder.first(0, 21));
    }

    @Test
    public void notMoreThanTheMost() {
        Lot l = lot(50_000_000, 5_000_000);
        assertEquals(190, Ladder.last(l, MOST));
        Lot near = lot(50_000_000, 5_000_000, new Lot.Rung(B, "B", 189));
        List<Ladder.Cell> cells = Ladder.cells(near, MOST, Ladder.SNAKE);
        // the part of 189..209: 189 is taken, 190 is the last one there can be
        assertEquals(189, cells.get(0).index());
        assertEquals(Ladder.State.TAKEN, cells.get(0).state());
        assertEquals(Ladder.State.FREE, cells.stream().filter(c -> c.index() == 190).findFirst().orElseThrow().state());
        assertEquals(1_000_000_000, cells.stream().filter(c -> c.index() == 190).findFirst().orElseThrow().sum());
        assertEquals(Ladder.State.TOO_MUCH, cells.stream().filter(c -> c.index() == 191).findFirst().orElseThrow().state());
        assertEquals(-1, Ladder.last(lot(MOST + 1, 1), MOST));
        assertEquals("no running over", Long.MAX_VALUE, Ladder.sum(lot(Long.MAX_VALUE - 1, 5), 3));
    }

    @Test
    public void anotherSnake() {
        List<Integer> small = List.of(10, 11, 12);
        Lot l = lot(5, 5, new Lot.Rung(B, "B", 2));
        List<Ladder.Cell> cells = Ladder.cells(l, MOST, small);
        assertEquals(3, cells.get(0).index());
        assertEquals(10, cells.get(0).slot());
        assertEquals(20, cells.get(0).sum());
    }

    @Test
    public void linesAreFilledIn() {
        List<String> out = Bids.fill(new ArrayList<>(List.of("a {x}", "{own}", "{n} {n|ставка|ставки|ставок}", "{two}")), "x", "1", "own", "", "n", "5", "two", "p\nq");
        assertEquals(List.of("a 1", "5 ставок", "p", "q"), out);
        assertEquals(List.of("21 ставка"), Bids.fill(List.of("{n} {n|ставка|ставки|ставок}"), "n", "21"));
        assertEquals(List.of("3 bids"), Bids.fill(List.of("{n} {n|bid|bids|bids}"), "n", "3"));
    }
}
