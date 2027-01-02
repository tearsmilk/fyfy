package me.tearsmilk.bowfy.mode;

import me.tearsmilk.bowfy.util.Params;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One line of an action list in modes.yml. */
public final class ActionSpec {

    public final String type;
    public final Params params;
    /** Actions inside this one (zone, chance). */
    public final List<ActionSpec> nested;
    public final double chance;
    public final int delay;

    private ActionSpec(Params p) {
        this.type = p.str("type", "").toLowerCase(Locale.ROOT).trim().replace('-', '_');
        this.params = p;
        this.nested = read(p.list("actions"));
        this.chance = p.num("chance", 100D);
        this.delay = p.ticks("delay", 0D);
    }

    public static List<ActionSpec> read(List<Params> raw) {
        List<ActionSpec> out = new ArrayList<>();
        for (Params p : raw) {
            out.add(new ActionSpec(p));
        }
        return out;
    }
}
