package me.tearsmilk.rainfy.util;

import java.util.Locale;

/** Durations in configs: "10s", "5m", "1h", "15t" (ticks). A plain number is seconds. */
public final class Times {

    private Times() {}

    /** @return ticks, or def when the text is empty or malformed */
    public static int ticks(String text, int def) {
        if (text == null || text.trim().isEmpty()) {
            return def;
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        char last = t.charAt(t.length() - 1);
        double unit = last == 't' ? 1 : last == 'm' ? 1200 : last == 'h' ? 72000 : 20;
        if (Character.isLetter(last)) {
            t = t.substring(0, t.length() - 1).trim();
        }
        try {
            return (int) Math.min(Integer.MAX_VALUE, Math.round(Double.parseDouble(t) * unit));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** 75 -> "1:15", 3661 -> "1:01:01". */
    public static String clock(long seconds) {
        long s = Math.max(0, seconds);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }
}
