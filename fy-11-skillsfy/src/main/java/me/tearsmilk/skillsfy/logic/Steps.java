package me.tearsmilk.skillsfy.logic;

import java.util.Collection;
import java.util.TreeSet;

/** On which levels something happens: every fifth one, or a list. */
public final class Steps {

    private final int every;
    private final int from;
    private final TreeSet<Integer> list;

    /** @param every 0 = only the list. @param from the first level for "every", 0 = no matter */
    public Steps(int every, int from, Collection<Integer> list) {
        if (every < 0 || from < 0 || every == 0 && list.isEmpty()) {
            throw new IllegalArgumentException("\"every: 5\" or \"levels: [10, 25]\" is expected");
        }
        this.every = every;
        this.from = from;
        this.list = new TreeSet<>(list);
    }

    public boolean at(int level) {
        return list.contains(level) || every > 0 && level >= from && level > 0 && level % every == 0;
    }
}
