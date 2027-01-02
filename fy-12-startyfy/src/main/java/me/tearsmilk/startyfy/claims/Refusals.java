package me.tearsmilk.startyfy.claims;

import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.BooleanSupplier;

/**
 * Claims forbid early, so that other plugins see it, and one of them may allow the thing again (a fight in an arena).
 * So the player is told only when everybody has spoken and it is still forbidden.
 */
final class Refusals {

    private static final class Word {
        final Event event;
        final BooleanSupplier still;
        final Runnable text;

        Word(Event event, BooleanSupplier still, Runnable text) {
            this.event = event;
            this.still = still;
            this.text = text;
        }
    }

    /** Events may run within others, so each word knows its own. An event stays on its thread. */
    private final ThreadLocal<List<Word>> waiting = ThreadLocal.withInitial(() -> new ArrayList<>(2));
    private final Set<Class<?>> heard = new CopyOnWriteArraySet<>();

    /** Listens to the end of every event that this listener looks at. */
    void hear(Listener own, Listener end, Plugin plugin) {
        for (Method m : own.getClass().getDeclaredMethods()) {
            if (m.isAnnotationPresent(EventHandler.class) && m.getParameterCount() == 1 && Event.class.isAssignableFrom(m.getParameterTypes()[0])) {
                hear(m.getParameterTypes()[0].asSubclass(Event.class), end, plugin);
            }
        }
    }

    void hear(Class<? extends Event> type, Listener end, Plugin plugin) {
        if (heard.add(type)) {
            Bukkit.getPluginManager().registerEvent(type, end, EventPriority.MONITOR, (l, event) -> over(event), plugin, false);
        }
    }

    void forget() {
        heard.clear();
    }

    /** Tells it at the end of the event if it is still cancelled then. */
    void later(Event event, Runnable text) {
        later(event, () -> event instanceof Cancellable && ((Cancellable) event).isCancelled(), text);
    }

    void later(Event event, BooleanSupplier still, Runnable text) {
        boolean known = false;
        for (Class<?> c : heard) {
            known |= c.isInstance(event);
        }
        if (!known) {
            text.run();
            return;
        }
        List<Word> words = waiting.get();
        for (Word w : words) {
            if (w.event == event) {
                return; // one text for one thing
            }
        }
        if (words.size() > 32) {
            words.clear(); // never expected: events whose end did not come
        }
        words.add(new Word(event, still, text));
    }

    private void over(Event event) {
        List<Word> words = waiting.get();
        for (Iterator<Word> i = words.iterator(); i.hasNext(); ) {
            Word w = i.next();
            if (w.event == event) {
                i.remove();
                if (w.still.getAsBoolean()) {
                    w.text.run();
                }
                return;
            }
        }
    }
}
