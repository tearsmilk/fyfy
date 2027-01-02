package me.tearsmilk.skillsfy.logic;

import java.util.List;

/**
 * A number that depends on the level of a perk. In the files: {@code 5} always the same, {@code [5, 8, 12]} one for each level
 * (the last one stays), {@code "5..25"} evenly from the first level to the greatest, {@code "5+3"} the first level and what each next one adds.
 */
public final class Scale {

    private final double[] list;
    private final double first;
    private final double last;
    private final double step;
    private final boolean range;

    private Scale(double[] list, double first, double last, double step, boolean range) {
        this.list = list;
        this.first = first;
        this.last = last;
        this.step = step;
        this.range = range;
    }

    public static Scale of(double value) {
        return new Scale(null, value, value, 0, false);
    }

    /** @throws IllegalArgumentException when it is none of the four forms */
    public static Scale parse(Object value) {
        if (value instanceof Number) {
            return of(finite(((Number) value).doubleValue(), value));
        }
        if (value instanceof List && !((List<?>) value).isEmpty()) {
            List<?> l = (List<?>) value;
            double[] out = new double[l.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = number(String.valueOf(l.get(i)), value);
            }
            return new Scale(out, 0, 0, 0, false);
        }
        String s = String.valueOf(value).replace(" ", "");
        int dots = s.indexOf("..");
        if (dots > 0) {
            return new Scale(null, number(s.substring(0, dots), value), number(s.substring(dots + 2), value), 0, true);
        }
        int sign = Math.max(s.indexOf('+', 1), s.indexOf('-', 1));
        if (sign > 0) {
            return new Scale(null, number(s.substring(0, sign), value), 0, number(s.substring(sign), value), false);
        }
        return of(number(s, value));
    }

    private static double number(String s, Object whole) {
        try {
            return finite(Double.parseDouble(s), whole);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("\"" + whole + "\" is not a number, a list, \"from..to\" or \"first+step\"");
        }
    }

    private static double finite(double v, Object whole) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            throw new IllegalArgumentException("\"" + whole + "\" is not a number");
        }
        return v;
    }

    /** @param level from 1; 0 and less count as 1 @param max the greatest level of the perk */
    public double at(int level, int max) {
        int n = Math.max(1, level);
        if (list != null) {
            return list[Math.min(n, list.length) - 1];
        }
        if (range) {
            return max <= 1 ? last : first + (last - first) * (Math.min(n, max) - 1) / (max - 1);
        }
        return first + step * (n - 1);
    }

    /** Without decimals that say nothing: 5, 7.5, 0.25. */
    public static String text(double v) {
        double r = Math.rint(v * 100) / 100;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }
}
