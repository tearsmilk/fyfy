package me.tearsmilk.bossfy.module;

import me.tearsmilk.bossfy.util.Problems;

/**
 * A separate part of the plugin. All methods are called on the main (global) thread.
 * Order: load() before the bosses are read, enable() after everything of the base works.
 */
public interface Module {

    /** Register abilities, looks and other things bosses.yml may name. Called once, before the first {@link #reload}. */
    default void load() {}

    /** Register listeners, commands, timers. Called once; configuration, texts and bosses are ready. */
    default void enable() {}

    /** Read own files. Called at start (after enable) and on /boss reload, always after config, texts and bosses. */
    default void reload() {}

    /** The same, for modules that find mistakes in their files: what is added here is logged and shown by /boss reload. */
    default void reload(Problems problems) {
        reload();
    }

    default void disable() {}
}
