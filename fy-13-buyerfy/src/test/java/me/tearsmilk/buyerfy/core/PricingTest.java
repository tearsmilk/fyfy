package me.tearsmilk.buyerfy.core;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PricingTest {

    private static double slow(double price, int n, double drop, double step, double most) {
        double sum = 0;
        for (int i = 0; i < n; i++) {
            sum += price * (100 - Math.min(most, drop + step * i)) / 100;
        }
        return sum;
    }

    @Test
    public void theFormulaIsTheSameAsPieceByPiece() {
        Random r = new Random(3);
        for (int i = 0; i < 5000; i++) {
            double price = r.nextDouble() * 50;
            int n = r.nextInt(3000);
            double most = r.nextInt(5) == 0 ? 0 : r.nextDouble() * 100;
            double drop = r.nextDouble() * 60;
            double step = r.nextInt(5) == 0 ? 0 : r.nextDouble() * 0.2;
            double want = slow(price, n, Math.min(drop, most), step, most);
            assertEquals(want, Pricing.sum(price, n, drop, step, most), 1e-6 * Math.max(1, want));
        }
        assertEquals(0, Pricing.sum(5, 0, 0, 1, 40), 0);
        assertEquals(0, Pricing.sum(5, -4, 0, 1, 40), 0);
    }

    @Test
    public void manySmallSalesNeverBringMore() {
        double all = Pricing.round(Pricing.sum(0.37, 640, 0, 0.01, 40), false);
        double small = 0;
        for (int i = 0; i < 640; i++) {
            small += Pricing.round(Pricing.sum(0.37, 1, i * 0.01, 0.01, 40), false);
        }
        assertTrue(small <= all + 1e-9);
    }

    @Test
    public void roundingGoesDown() {
        assertEquals(1.23, Pricing.round(1.2399, false), 0);
        assertEquals(1, Pricing.round(1.99, true), 0);
        assertEquals("0.1 * 3 is 0.30000000000000004 or a little less", 0.3, Pricing.round(0.1 + 0.2 - 1e-12, false), 0);
        assertEquals(0, Pricing.round(0.004, false), 0);
    }

    @Test
    public void cheapGoodsKeepTheirPrice() {
        assertEquals(0.004, Pricing.cents(0.004), 0);
        assertEquals(12.35, Pricing.cents(12.3456), 0);
    }

    @Test
    public void demandComesBack() {
        assertEquals(7.5, Pricing.recovered(10, 0.5, 5 * 60000), 1e-9);
        assertEquals(0, Pricing.recovered(10, 0.5, 60 * 60000), 0);
        assertEquals("a clock that is set back", 10, Pricing.recovered(10, 0.5, -5), 0);
    }
}
