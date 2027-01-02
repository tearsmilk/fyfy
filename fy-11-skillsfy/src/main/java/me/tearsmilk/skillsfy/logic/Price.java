package me.tearsmilk.skillsfy.logic;

/** "500" or "500 playerpoints". */
public final class Price {

    public final double amount;
    /** null = the economy of the config */
    public final String currency;

    public Price(double amount, String currency) {
        this.amount = amount;
        this.currency = currency;
    }

    /** @param value null = free. @throws IllegalArgumentException when it is not a price */
    public static Price parse(Object value) {
        if (value == null) {
            return new Price(0, null);
        }
        String[] w = String.valueOf(value).trim().split("\\s+");
        double v;
        try {
            v = Double.parseDouble(w[0].replace(',', '.'));
        } catch (NumberFormatException e) {
            v = -1;
        }
        if (!(v >= 0) || v > 1e12 || w.length > 2) {
            throw new IllegalArgumentException("\"" + value + "\" is not a price, 500 or \"500 playerpoints\" is expected");
        }
        return new Price(Math.round(v * 100) / 100D, w.length > 1 ? w[1] : null);
    }
}
