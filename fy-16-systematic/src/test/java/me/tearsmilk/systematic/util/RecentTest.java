package me.tearsmilk.systematic.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class RecentTest {

    @Test
    public void theLongestUnusedGoesFirst() {
        Recent<String, Integer> r = new Recent<>(3);
        r.put("a", 1);
        r.put("b", 2);
        r.put("c", 3);
        r.get("a");
        r.put("d", 4);
        assertNull(r.get("b"));
        assertEquals(Integer.valueOf(1), r.get("a"));
        for (int i = 0; i < 1000; i++) {
            r.put("x" + i, i);
        }
        assertEquals(3, r.size());
    }

    @Test
    public void manyThreads() throws Exception {
        Recent<Integer, Integer> r = new Recent<>(50);
        AtomicInteger wrong = new AtomicInteger();
        List<Thread> all = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            Thread x = new Thread(() -> {
                for (int i = 0; i < 20000; i++) {
                    int key = i % 120;
                    Integer v = r.get(key);
                    if (v != null && v != key * 7) {
                        wrong.incrementAndGet();
                    }
                    r.put(key, key * 7);
                }
            });
            all.add(x);
            x.start();
        }
        for (Thread x : all) {
            x.join();
        }
        assertEquals(0, wrong.get());
        assertEquals(50, r.size());
    }
}
