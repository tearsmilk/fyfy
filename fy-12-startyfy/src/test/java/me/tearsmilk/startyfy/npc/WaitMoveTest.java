package me.tearsmilk.startyfy.npc;

import org.junit.Test;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;

public class WaitMoveTest {

    @Test
    public void waitsFollow() {
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        Map<String, Long> w = new ConcurrentHashMap<>();
        w.put(a + " shop", 5L);
        w.put(b + " shop", 3L);
        w.put(b + " bank", 9L);
        w.put(new UUID(0, 3) + " shop", 4L);
        for (int i = 0; i < 2; i++) { // the second time there is nothing to move
            NpcModule.move(w, a, b);
            assertEquals(3, w.size());
            assertEquals(5L, (long) w.get(b + " shop"));
            assertEquals(9L, (long) w.get(b + " bank"));
        }
        NpcModule.move(w, b, b);
        assertEquals(3, w.size());
    }
}
