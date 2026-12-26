package me.tearsmilk.eventyfy.api;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Request;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.event.VolcanoService;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

/** For other plugins. Everything here may be called from any thread. */
public final class EventyFyApi {

    private EventyFyApi() {}

    private static EventyFyPlugin plugin() {
        return JavaPlugin.getPlugin(EventyFyPlugin.class);
    }

    /** The active event or null, a volcano or a tree: {@link VolcanoKind#event}. Its place is null while it is being searched. */
    public static Volcano current() {
        return plugin().volcanoes().current();
    }

    public static boolean inZone(Location location) {
        Volcano v = current();
        return v != null && v.inZone(location);
    }

    /** Seconds to the next planned event, or -1. */
    public static long nextIn() {
        return plugin().cycle().nextIn();
    }

    /**
     * Ask for an event.
     *
     * @param kind id, or null for a random one of any event
     * @param at   null for a random place from the config
     * @param around how far from it a good spot may be looked for; 0 = exactly there
     */
    public static VolcanoService.Answer start(String kind, Location at, int around) {
        VolcanoKind k = plugin().kinds().get(kind);
        if (kind != null && k == null) {
            return VolcanoService.Answer.IMPOSSIBLE;
        }
        return start(new Request(k, Request.Source.API, at, around, null, null));
    }

    /** Ask for any kind of this event, null = of any event. The other parameters as above. */
    public static VolcanoService.Answer startRandom(EventType event, Location at, int around) {
        return start(new Request(null, event, Request.Source.API, at, around, null, null));
    }

    /** The same with callbacks: extend {@link Request}. */
    public static VolcanoService.Answer start(Request request) {
        return plugin().volcanoes().start(request);
    }

    /** Stop the active event, the land comes back. */
    public static void stop() {
        EventyFyPlugin p = plugin();
        p.sched().global(() -> p.volcanoes().stop());
    }
}
