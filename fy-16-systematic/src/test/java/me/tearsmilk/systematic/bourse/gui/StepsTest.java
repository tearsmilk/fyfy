package me.tearsmilk.systematic.bourse.gui;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class StepsTest {

    @Test
    public void buttonsGoFromMinusFiftyToPlusFifty() {
        assertArrayEquals(new int[] {-50, -25, -10, -5, 5, 10, 25, 50}, Steps.BUTTONS);
        assertEquals("-50", Steps.label(-50));
        assertEquals("+5", Steps.label(5));
    }

    @Test
    public void amountStaysBetweenTheLeastAndTheMost() {
        assertEquals(10, Steps.change(5, 5, 5, 45));
        assertEquals(5, Steps.change(10, -50, 5, 45));
        assertEquals(45, Steps.change(30, 25, 5, 45));
        assertEquals(45, Steps.change(45, 50, 5, 45));
        assertEquals(5, Steps.change(5, -5, 5, 45));
        assertEquals(3, Steps.change(3, 5, 3, 3)); // the last three credits of an order
    }

    @Test
    public void theLeastWhenEvenThatIsTooMuch() {
        assertEquals(5, Steps.change(5, 5, 5, 4)); // as the preview of the core keeps it, so the window does not flicker
        assertEquals(5, Steps.change(0, 50, 5, 0));
    }

    @Test
    public void somebodyElseSoldMeanwhile() {
        assertEquals(20, Steps.keep(40, 5, 20));
        assertEquals(5, Steps.keep(0, 5, 20));
    }

    @Test
    public void limits() {
        assertEquals(12, Steps.affordable(1_250_000, 100_000));
        assertEquals(0, Steps.affordable(99_999, 100_000));
        assertEquals(0, Steps.affordable(Double.NaN, 100_000));
        assertEquals(0, Steps.affordable(500, 0));
        assertEquals(5, Steps.sellable(53, 5));
        assertEquals(3, Steps.sellable(3, 45));
        assertEquals(0, Steps.sellable(-1, 45));
        assertEquals(1_250_005, Steps.coins(5, 250_001));
        assertEquals(-1, Steps.coins(Long.MAX_VALUE / 2, 3));
    }

    @Test
    public void looks() {
        assertEquals(1, Steps.stack(0));
        assertEquals(45, Steps.stack(45));
        assertEquals(64, Steps.stack(1000));
        assertEquals("1,250,005", Steps.number(1_250_005));
        assertEquals("255,559", Steps.number(255_559));
        assertEquals("999", Steps.number(999));
        assertArrayEquals(new long[] {47, 59}, Steps.left(48 * 3600_000L - 90_000));
        assertArrayEquals(new long[] {0, 1}, Steps.left(20_000));
        assertArrayEquals(new long[] {0, 0}, Steps.left(-5));
    }

    @Test
    public void pagesOfOrders() {
        assertEquals(1, Steps.pages(0, 45));
        assertEquals(1, Steps.pages(45, 45));
        assertEquals(2, Steps.pages(46, 45));
        assertEquals(3, Steps.pages(91, 45));
        assertEquals(0, Steps.page(-1, 3));
        assertEquals(2, Steps.page(2, 3));
        assertEquals(1, Steps.page(5, 2)); // orders went away while he was on the last page
        assertEquals(0, Steps.page(0, 1));
    }
}
