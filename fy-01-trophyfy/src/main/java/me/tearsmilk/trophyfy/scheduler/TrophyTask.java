package me.tearsmilk.trophyfy.scheduler;

/** A cancellable repeating task, independent of the underlying scheduler. */
public interface TrophyTask {
    void cancel();
}
