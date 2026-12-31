package me.tearsmilk.startyfy.custom;

import java.util.List;

/**
 * Runs the actions of a click one after another. An action goes on to the next one by calling "next" (at once or later,
 * for example after a console command on another thread); one that fails (not enough money) does not, and the rest is
 * skipped. "delay: N" waits N ticks. No Bukkit.
 */
final class Steps {

    interface Doer {
        /** Do it and call next when the following action may run; do not call it to stop here. */
        void run(Action action, Runnable next);

        /** Run then after so many ticks. */
        void later(long ticks, Runnable then);
    }

    private Steps() {}

    /** @param done after the last action, not when one of them stopped the row; may be null */
    static void run(List<Action> actions, Doer doer, Runnable done) {
        step(actions, 0, doer, done);
    }

    private static void step(List<Action> actions, int at, Doer doer, Runnable done) {
        if (at >= actions.size()) {
            if (done != null) {
                done.run();
            }
            return;
        }
        Action a = actions.get(at);
        boolean[] went = {false};
        Runnable next = () -> { // one step goes on once, however often it is told to
            if (!went[0]) {
                went[0] = true;
                step(actions, at + 1, doer, done);
            }
        };
        if (a.type == Action.Type.DELAY) {
            doer.later((long) a.number, next);
        } else {
            doer.run(a, next);
        }
    }
}
