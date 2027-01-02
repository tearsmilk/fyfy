package me.tearsmilk.systematic.bourse.gui;

/**
 * "Click again to be sure": the second click counts only on the button that already asked, a moment later and not too
 * late. Two clicks of one double click land on the button that did not ask yet, so they never do it. No Bukkit.
 */
final class TwoClicks {

    /** The second click has to come so much later: a double click is faster. */
    static final long GAP = 400;
    /** And no later than this. */
    static final long WINDOW = 5000;

    private long at;
    private long what = -1;

    /** Whether the button asks now. @param id what it is about: another order does not inherit the question */
    boolean asking(long now, long id) {
        return what == id && now - at <= WINDOW;
    }

    /**
     * @param shown whether the button he clicked said "click again", as it was drawn
     * @return true = do it now
     */
    boolean click(long now, long id, boolean shown) {
        if (shown && asking(now, id)) {
            if (now - at < GAP) {
                return false; // still the same double click
            }
            at = 0;
            what = -1;
            return true;
        }
        at = now;
        what = id;
        return false;
    }
}
