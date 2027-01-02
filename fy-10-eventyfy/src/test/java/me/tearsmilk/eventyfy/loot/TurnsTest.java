package me.tearsmilk.eventyfy.loot;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;

public class TurnsTest {

    private final UUID a = new UUID(0, 1);
    private final UUID b = new UUID(0, 2);
    private final Deque<Runnable> global = new ArrayDeque<>();
    private final List<String> done = new ArrayList<>();
    private boolean running = true;
    private final Turns turns = new Turns(global::add, () -> running);

    private void tick() {
        while (!global.isEmpty()) {
            global.poll().run();
        }
    }

    private Runnable step(String name) {
        return () -> done.add(name);
    }

    private void moved() {
        turns.done(a);
        turns.done(b);
        tick();
    }

    @Test
    public void aMoveWithNothingInTheWayNeedsNoServerThread() {
        turns.both(a, b, step("move"));
        assertEquals(Collections.singletonList("move"), done);
    }

    @Test
    public void aMoveWaitsForThePaymentsOfBothAndLaterOnesForIt() {
        turns.take(a, step("pay a"));
        turns.take(b, step("pay b"));
        turns.both(b, a, step("move"));
        turns.take(a, step("late a"));
        tick();
        turns.done(a);
        tick();
        assertEquals(Arrays.asList("pay a", "pay b"), done);
        turns.done(b);
        tick();
        assertEquals(Arrays.asList("pay a", "pay b", "move"), done);
        moved();
        assertEquals(Arrays.asList("pay a", "pay b", "move", "late a"), done);
        turns.done(a);
        turns.both(a, b, step("again"));
        assertEquals("again", done.get(4));
    }

    @Test
    public void thereAndBackDoNotBlockEachOther() {
        turns.take(a, step("pay"));
        turns.both(a, b, step("there"));
        turns.both(b, a, step("back"));
        tick();
        turns.done(a);
        tick();
        assertEquals(Arrays.asList("pay", "there"), done);
        moved();
        assertEquals(Arrays.asList("pay", "there", "back"), done);
    }

    @Test
    public void nothingBeginsWhenThePluginStops() {
        turns.take(a, step("pay"));
        turns.take(a, step("never"));
        tick();
        running = false;
        turns.done(a);
        tick();
        assertEquals(Collections.singletonList("pay"), done);
    }
}
