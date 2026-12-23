package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.event.Request;
import me.tearsmilk.volcanofy.event.Volcano;
import me.tearsmilk.volcanofy.event.VolcanoService;
import me.tearsmilk.volcanofy.kind.VolcanoKind;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

/** For other plugins. Everything here may be called from any thread. */
public final class VolcanoFyApi {

    private VolcanoFyApi() {}

    private static VolcanoFyPlugin plugin() {
        return JavaPlugin.getPlugin(VolcanoFyPlugin.class);
    }

    /** The active volcano or null. Its place is null while it is being searched. */
    public static Volcano current() {
        return plugin().volcanoes().current();
    }

    public static boolean inZone(Location location) {
        Volcano v = current();
        return v != null && v.inZone(location);
    }

    /** Seconds to the next planned volcano, or -1. */
    public static long nextIn() {
        return plugin().cycle().nextIn();
    }

    /**
     * Ask for a volcano.
     *
     * @param kind id, or null for a random one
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

    /** The same with callbacks: extend {@link Request}. */
    public static VolcanoService.Answer start(Request request) {
        return plugin().volcanoes().start(request);
    }

    /** Stop the active volcano, the land comes back. */
    public static void stop() {
        VolcanoFyPlugin p = plugin();
        p.sched().global(() -> p.volcanoes().stop());
    }
}
