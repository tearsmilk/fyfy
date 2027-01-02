package me.tearsmilk.rainfy.util;

import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Numbers in configs: "5" or a random one from "2-6" ("-3--1" works too). */
public final class Ranges {

    private static final Pattern RANGE = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*-\\s*(-?\\d+(?:\\.\\d+)?)");

    private Ranges() {}

    /** Whole ends give whole numbers. */
    public static double roll(String text, double def) {
        if (text == null || text.trim().isEmpty()) {
            return def;
        }
        String t = text.trim();
        Matcher m = RANGE.matcher(t);
        try {
            if (!m.matches()) {
                return Double.parseDouble(t);
            }
            double a = Double.parseDouble(m.group(1));
            double b = Double.parseDouble(m.group(2));
            double min = Math.min(a, b);
            double max = Math.max(a, b);
            if (min == Math.rint(min) && max == Math.rint(max)) {
                return min + Math.floor(ThreadLocalRandom.current().nextDouble() * (max - min + 1));
            }
            return Math.round((min + ThreadLocalRandom.current().nextDouble() * (max - min)) * 100D) / 100D;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static boolean valid(String text) {
        return !Double.isNaN(roll(text, Double.NaN));
    }

    /** 5.0 -> "5", 2.50 -> "2.5". */
    public static String show(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? String.valueOf((long) value) : String.valueOf(Math.round(value * 100D) / 100D);
    }
}
