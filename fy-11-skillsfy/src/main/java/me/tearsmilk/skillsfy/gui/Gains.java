package me.tearsmilk.skillsfy.gui;

/**
 * What the bar of one player shows: XP of one skill is added up as long as it keeps coming.
 * Many gains at once (a cut tree) are one redraw. Only on the thread of the player.
 */
final class Gains {

    private final long keep;
    private String skill;
    private double sum;
    private long last;
    private boolean waiting;

    /** @param keep the sum starts anew after so many milliseconds without XP */
    Gains(long keep) {
        this.keep = keep;
    }

    /** @return whether a redraw has to be planned; false while one is on its way already */
    boolean add(String id, double amount, long now) {
        if (!id.equals(skill) || now - last >= keep) {
            skill = id;
            sum = 0;
        }
        sum += amount;
        last = now;
        boolean plan = !waiting;
        waiting = true;
        return plan;
    }

    void drawn() {
        waiting = false;
    }

    /** Whether the bar may go now. */
    boolean over(long now) {
        return now - last >= keep;
    }

    String skill() {
        return skill;
    }

    double sum() {
        return sum;
    }
}
