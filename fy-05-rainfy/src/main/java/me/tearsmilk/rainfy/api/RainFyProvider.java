package me.tearsmilk.rainfy.api;

/** Gives the API of the enabled plugin. */
public final class RainFyProvider {

    private static volatile RainFyApi api;

    private RainFyProvider() {}

    /** @throws IllegalStateException when RainFy is not enabled; add it to depend or softdepend */
    public static RainFyApi get() {
        RainFyApi now = api;
        if (now == null) {
            throw new IllegalStateException("RainFy is not enabled");
        }
        return now;
    }

    /** Internal. */
    public static void set(RainFyApi value) {
        api = value;
    }
}
