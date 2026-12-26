package me.tearsmilk.kitfy.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lengths of time as people write them: 90, 30m, 1d 4h, also with Russian letters. */
public final class Span {

    private static final Pattern PART = Pattern.compile("(\\d{1,9})\\s*([a-z\\u0430-\\u044f]*)");

    private Span() {}

    /** Seconds; a bare number is seconds. -1 = it is not a length of time. */
    public static long seconds(Object raw) {
        String text = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        Matcher m = PART.matcher(text);
        long sum = 0;
        int end = 0;
        while (m.find()) {
            long unit = unit(m.group(2));
            if (unit < 0 || !text.substring(end, m.start()).trim().isEmpty()) {
                return -1;
            }
            sum += Long.parseLong(m.group(1)) * unit;
            end = m.end();
        }
        return end == 0 || !text.substring(end).trim().isEmpty() ? -1 : sum;
    }

    private static long unit(String word) {
        switch (word) {
            case "":
            case "s":
            case "sec":
            case "\u0441":
            case "\u0441\u0435\u043a":
                return 1;
            case "m":
            case "min":
            case "\u043c":
            case "\u043c\u0438\u043d":
                return 60;
            case "h":
            case "\u0447":
                return 3600;
            case "d":
            case "\u0434":
                return 86400;
            case "w":
            case "\u043d":
            case "\u043d\u0435\u0434":
                return 604800;
            default:
                return -1;
        }
    }

    /** The shortest way to write it: 57600 -> 16h. */
    public static String text(long seconds) {
        StringBuilder out = new StringBuilder();
        long rest = Math.max(0, seconds);
        long[] size = {86400, 3600, 60, 1};
        String[] name = {"d", "h", "m", "s"};
        for (int i = 0; i < 4; i++) {
            if (rest / size[i] > 0) {
                out.append(out.length() == 0 ? "" : " ").append(rest / size[i]).append(name[i]);
                rest %= size[i];
            }
        }
        return out.length() == 0 ? "0" : out.toString();
    }
}
