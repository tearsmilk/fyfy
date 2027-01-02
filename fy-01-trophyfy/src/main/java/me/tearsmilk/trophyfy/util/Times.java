package me.tearsmilk.trophyfy.util;

/** Compact human-readable durations, e.g. "1h 05m 09s". */
public final class Times {

    private Times() {}

    public static String format(long totalSeconds, String h, String m, String s) {
        if (totalSeconds < 0) {
            totalSeconds = 0;
        }
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format("%d%s %02d%s %02d%s", hours, h, minutes, m, seconds, s);
        }
        if (minutes > 0) {
            return String.format("%d%s %02d%s", minutes, m, seconds, s);
        }
        return seconds + s;
    }
}
