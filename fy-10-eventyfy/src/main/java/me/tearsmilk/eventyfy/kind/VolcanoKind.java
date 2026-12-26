package me.tearsmilk.eventyfy.kind;

import me.tearsmilk.eventyfy.eruption.EruptionSpec;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Play;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import me.tearsmilk.eventyfy.tree.PresentSpec;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** One kind of an event, from volcanoes.yml or trees.yml. Immutable: a running volcano keeps the kind it began with after a reload. */
public final class VolcanoKind {

    public final EventType event;
    /** What happens on it: Eruptions or Presents. */
    public final Play play;
    /** Unique among all events. */
    public final String id;
    /** With colour codes, raw. */
    public final String name;
    public final List<String> lore;
    /** For {@link me.tearsmilk.eventyfy.util.Items#parse}. */
    public final String icon;
    /** Share among the random ones of its event; 0 = only by command or seed. */
    public final double weight;
    public final boolean enabled;
    /** Main colour, for dust, seeds and bars. */
    public final int[] color;
    /** BossBar colour name. */
    public final String bar;
    /** Own seconds of some phases, by {@link me.tearsmilk.eventyfy.event.Phase#key}. */
    public final Map<String, Integer> phases;
    public final TerrainSpec mountain;
    /** Null when it is not a volcano. */
    public final EruptionSpec eruption;
    /** Null when it is not a tree. */
    public final PresentSpec presents;

    VolcanoKind(EventType event, Play play, String id, String name, List<String> lore, String icon, double weight, boolean enabled, int[] color, String bar,
                Map<String, Integer> phases, TerrainSpec mountain, EruptionSpec eruption, PresentSpec presents) {
        this.event = event;
        this.play = play;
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
        this.presents = presents;
    }

    /** Ids of all loot tables it takes from. */
    public Collection<String> tables() {
        return presents != null ? presents.tables() : Arrays.asList(eruption.loot, eruption.heartLoot);
    }
}
