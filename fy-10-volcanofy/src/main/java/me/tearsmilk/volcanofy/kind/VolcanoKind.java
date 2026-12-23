package me.tearsmilk.volcanofy.kind;

import me.tearsmilk.volcanofy.eruption.EruptionSpec;
import me.tearsmilk.volcanofy.terrain.MountainSpec;

import java.util.List;
import java.util.Map;

/** One kind from volcanoes.yml. Immutable: a running volcano keeps the kind it began with after a reload. */
public final class VolcanoKind {

    public final String id;
    /** With colour codes, raw. */
    public final String name;
    public final List<String> lore;
    /** For {@link me.tearsmilk.volcanofy.util.Items#parse}. */
    public final String icon;
    /** Share among random volcanoes; 0 = only by command or seed. */
    public final double weight;
    public final boolean enabled;
    /** Main colour, for dust, seeds and bars. */
    public final int[] color;
    /** BossBar colour name. */
    public final String bar;
    /** Own seconds of some phases, by {@link me.tearsmilk.volcanofy.event.Phase#key}. */
    public final Map<String, Integer> phases;
    public final MountainSpec mountain;
    public final EruptionSpec eruption;

    VolcanoKind(String id, String name, List<String> lore, String icon, double weight, boolean enabled, int[] color, String bar,
                Map<String, Integer> phases, MountainSpec mountain, EruptionSpec eruption) {
        this.id = id;
        this.name = name;
        this.lore = lore;
        this.icon = icon;
        this.weight = weight;
        this.enabled = enabled;
        this.color = color;
        this.bar = bar;
        this.phases = phases;
        this.mountain = mountain;
        this.eruption = eruption;
    }
}
