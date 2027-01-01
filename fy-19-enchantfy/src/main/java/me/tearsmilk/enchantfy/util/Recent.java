package me.tearsmilk.enchantfy.util;

import java.util.LinkedHashMap;
import java.util.Map;

/** Remembers the last things that were asked for. Any thread. */
public final class Recent<K, V> {

    private final Map<K, V> map;

    public Recent(int most) {
        this.map = new LinkedHashMap<K, V>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > most;
            }
        };
    }

    /** Null when it is not known (any more). */
    public synchronized V get(K key) {
        return map.get(key);
    }

    public synchronized void put(K key, V value) {
        map.put(key, value);
    }

    public synchronized void clear() {
        map.clear();
    }

    public synchronized int size() {
        return map.size();
    }
}
