package me.tearsmilk.volcanofy.kind;

import me.tearsmilk.volcanofy.eruption.EruptionSpec;
import me.tearsmilk.volcanofy.event.Phase;
import me.tearsmilk.volcanofy.terrain.MountainSpec;
import me.tearsmilk.volcanofy.util.Params;
import me.tearsmilk.volcanofy.util.Problems;
import me.tearsmilk.volcanofy.util.Weighted;
import org.bukkit.boss.BarColor;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** volcanoes.yml. Read on the global thread, used on any. */
public final class KindRegistry {

    private volatile Map<String, VolcanoKind> kinds = Collections.emptyMap();

    public void load(ConfigurationSection root, Problems problems) {
        Map<String, VolcanoKind> next = new LinkedHashMap<>();
        ConfigurationSection all = root.getConfigurationSection("volcanoes");
        if (all == null) {
            problems.add("volcanoes.yml", "no block 'volcanoes:'");
            kinds = next;
            return;
        }
        for (String key : all.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            if (!id.matches("[a-z0-9_-]{1,32}")) {
                problems.add("volcanoes.yml", "the name '" + key + "' may have only latin letters, digits, _ and -");
                continue;
            }
            Params p = new Params(all.getConfigurationSection(key), "volcanoes.yml, " + key, problems);
            String bar = p.string("bar", "RED").toUpperCase(Locale.ROOT);
            try {
                BarColor.valueOf(bar);
            } catch (IllegalArgumentException e) {
                p.problem("'bar' must be PINK, BLUE, RED, GREEN, YELLOW, PURPLE or WHITE, found '" + bar + "'");
                bar = "RED";
            }
            Map<String, Integer> phases = new LinkedHashMap<>();
            Params own = p.child("phases");
            for (Phase f : new Phase[] {Phase.COUNTDOWN, Phase.TREMOR, Phase.GROWTH, Phase.RUMBLE, Phase.ERUPTION, Phase.COOLING, Phase.SINKING}) {
                if (own.has(f.key())) {
                    phases.put(f.key(), own.integer(f.key(), 30, 1, 3600));
                }
            }
            own.finish();
            Params mountain = p.child("mountain");
            Params eruption = p.child("eruption");
            next.put(id, new VolcanoKind(id, p.text("name", id), p.lines("lore"), p.string("icon", "MAGMA_BLOCK"), p.number("weight", 10, 0, 1e6),
                    p.flag("enabled", true), p.color("color", "#FF6A00"), bar, phases, MountainSpec.read(mountain), EruptionSpec.read(eruption)));
            mountain.finish();
            eruption.finish();
            p.finish();
        }
        kinds = next;
    }

    /** All enabled kinds in the order of the file. */
    public Collection<VolcanoKind> all() {
        List<VolcanoKind> out = new ArrayList<>(kinds.values());
        out.removeIf(k -> !k.enabled);
        return out;
    }

    /** Any case; null when there is no such enabled kind. */
    public VolcanoKind get(String id) {
        VolcanoKind k = id == null ? null : kinds.get(id.toLowerCase(Locale.ROOT));
        return k == null || !k.enabled ? null : k;
    }

    /** By weight, or null when nothing may come at random. */
    public VolcanoKind random(Random random) {
        Weighted<VolcanoKind> w = new Weighted<>();
        all().forEach(k -> w.add(k, k.weight));
        return w.pick(random);
    }
}
