package me.tearsmilk.systematic.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Numbers as players write them: 60000, 60 000, 60k, 1.5m, also with the Russian letters. */
public final class Numbers {

    private static final Pattern NUMBER = Pattern.compile("(\\d{1,12})(?:[.,](\\d{1,3}))?([kкmм]{0,2})");

    private Numbers() {}

    /** Hundredths; -1 = it is none. */
    public static long cents(String text) {
        Matcher m = NUMBER.matcher(text.toLowerCase(Locale.ROOT).replaceAll("[ _]", ""));
        if (!m.matches()) {
            return -1;
        }
        double out = Double.parseDouble(m.group(1) + "." + (m.group(2) == null ? "0" : m.group(2)));
        for (char c : m.group(3).toCharArray()) {
            out *= c == 'm' || c == 'м' ? 1_000_000 : 1000; // the second one is Russian
        }
        return out > 1e13 ? -1 : Math.round(out * 100);
    }

    /** A whole number; -1 = it is none. */
    public static int count(String text) {
        long cents = cents(text);
        return cents < 0 || cents % 100 != 0 || cents / 100 > 1_000_000 ? -1 : (int) (cents / 100);
    }
}
