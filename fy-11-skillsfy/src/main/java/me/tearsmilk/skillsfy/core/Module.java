package me.tearsmilk.skillsfy.core;

import me.tearsmilk.skillsfy.util.Problems;

/** A part of the plugin. All methods are called on the main (global) thread. */
public interface Module {

    /** Once, after config and texts are read and the storages work: listeners, commands, timers. */
    default void enable() {}

    /** Read own settings. After enable() and on every /skillsfy reload; config and texts are fresh. Mistakes of the owner go to problems. */
    default void reload(Problems problems) {}

    /** Before the storages are saved for the last time. */
    default void disable() {}
}
