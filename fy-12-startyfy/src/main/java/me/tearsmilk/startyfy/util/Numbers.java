package me.tearsmilk.startyfy.util;

import java.util.Locale;

/** How numbers look. */
public final class Numbers {

    private Numbers() {}

    /** 412626 as 412,626. */
    public static String of(long n, String separator) {
        return String.format(Locale.ROOT, "%,d", n).replace(",", separator);
    }

    /** The two biggest parts: "29d 4h", "4h 12m", "0m". @param units of days, hours, minutes */
    public static String played(long seconds, String... units) {
        long[] n = {seconds / 86400, seconds / 3600 % 24, seconds / 60 % 60};
        int first = n[0] > 0 ? 0 : n[1] > 0 ? 1 : 2;
        String out = n[first] + units[first];
        return first < 2 && n[first + 1] > 0 ? out + " " + n[first + 1] + units[first + 1] : out;
    }
}
