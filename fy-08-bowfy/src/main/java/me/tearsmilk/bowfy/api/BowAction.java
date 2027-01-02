package me.tearsmilk.bowfy.api;

import me.tearsmilk.bowfy.util.Params;

/** An action for the lists in modes.yml. Register it with {@link BowFyApi#registerAction}. */
public interface BowAction {

    /** Runs on the thread that owns the location, the target and the shooter. */
    void run(ShotContext context, Params settings);
}
