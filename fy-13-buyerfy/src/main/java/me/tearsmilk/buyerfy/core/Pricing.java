package me.tearsmilk.buyerfy.core;

/** The arithmetic of a sale. Demand is a drop of the price in percent points: 0 = nobody has sold any. */
public final class Pricing {

    private Pricing() {}

    /** Demand comes back with time. */
    public static double recovered(double drop, double perMinute, long millis) {
        return Math.max(0D, drop - perMinute * Math.max(0L, millis) / 60000D);
    }

    /**
     * What n pieces bring when every piece makes the next one cheaper.
     *
     * @param drop percent points the price is down before the first piece
     * @param step percent points one piece takes off
     * @param most the drop never gets bigger than this
     */
    public static double sum(double price, int n, double drop, double step, double most) {
        if (n <= 0) {
            return 0D;
        }
        double start = Math.min(drop, most);
        int falling = step <= 0 ? n : (int) Math.min(n, Math.max(0D, Math.ceil((most - start) / step - 1e-9)));
        double percent = falling * (100D - start) - step * falling * (falling - 1D) / 2D;
        return price / 100D * (percent + (n - falling) * (100D - most));
    }

    /** Always down, on the total of a sale and not on every piece: selling one by one never brings more. */
    public static double round(double sum, boolean whole) {
        return whole ? Math.floor(sum + 1e-6) : Math.floor(sum * 100D + 1e-6) / 100D;
    }

    /** A price of one piece: two digits, very cheap goods have up to four. */
    public static double cents(double price) {
        double size = Math.abs(price);
        double digits = size < 0.01 ? 10000D : size < 0.1 ? 1000D : 100D;
        return Math.round(price * digits) / digits;
    }
}
