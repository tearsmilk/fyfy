package me.tearsmilk.startyfy.motd;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** Which one of several is shown now. */
final class Turns {

    enum Mode { RANDOM, ROTATE, FIXED }

    private final Mode mode;
    private final int seconds;
    private final int fixed;

    Turns(Mode mode, int seconds, int fixed) {
        this.mode = mode;
        this.seconds = Math.max(1, seconds);
        this.fixed = fixed;
    }

    /** Null when there is no such mode. */
    static Mode mode(String word) {
        try {
            return Mode.valueOf(String.valueOf(word).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** @param size at least 1 */
    int pick(int size, long millis) {
        switch (mode) {
            case RANDOM:
                return ThreadLocalRandom.current().nextInt(size);
            case ROTATE:
                return (int) (millis / 1000 / seconds % size);
            default:
                return Math.max(1, Math.min(size, fixed)) - 1;
        }
    }
}
