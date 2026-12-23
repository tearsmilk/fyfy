package me.tearsmilk.volcanofy.event;

import me.tearsmilk.volcanofy.kind.VolcanoKind;
import org.bukkit.Location;

import java.util.UUID;

/**
 * Who asks for a volcano. After an accepted {@link VolcanoService#start} exactly one of {@link #started}
 * and {@link #failed} is called, once, on the global thread (or while the plugin is being disabled).
 */
public class Request {

    public enum Source { SCHEDULE, COMMAND, SEED, API }

    /** Null: a random one by weight. */
    public final VolcanoKind kind;
    public final Source source;
    /** Null: a random place from the config. With {@link #around} 0 exactly this block column, otherwise a good spot near it. */
    public final Location at;
    public final int around;
    /** The player behind it, or null. */
    public final UUID by;
    public final String byName;

    public Request(VolcanoKind kind, Source source, Location at, int around, UUID by, String byName) {
        this.kind = kind;
        this.source = source;
        this.at = at;
        this.around = around;
        this.by = by;
        this.byName = byName == null ? "" : byName;
    }

    /** The place is found and announced; the countdown runs. It can still fail. */
    public void placed(Volcano volcano) {}

    /** The mountain begins to grow: from now on a seed is spent. */
    public void started(Volcano volcano) {}

    /** @param reason a key under "fail.": no-place, stopped, changed, error, cancelled, shutdown */
    public void failed(String reason) {}
}
