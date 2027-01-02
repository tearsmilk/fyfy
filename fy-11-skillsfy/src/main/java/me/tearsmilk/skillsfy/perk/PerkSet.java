package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.data.Data;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The perks of one player, sorted by the moments they wait for. Made anew when his data change; reading needs no lock. */
final class PerkSet {

    static final Effect.Live[] NONE = new Effect.Live[0];

    /** Of the data it was made from; replaced by an equal one to compare quickly. */
    volatile Map<String, Integer> perks;
    final PerkBook book;
    private final Map<Effect.Hook, Effect.Live[]> live = new EnumMap<>(Effect.Hook.class);
    final List<Perk> active = new ArrayList<>();
    double moreEnergy;
    double moreRegen;

    PerkSet(PerkModule module, PerkBook book, Data data) {
        this.book = book;
        this.perks = data.perks;
        Map<Effect.Hook, List<Effect.Live>> all = new EnumMap<>(Effect.Hook.class);
        for (Perk p : book.all()) {
            int level = Math.min(p.node.max, data.perk(p.id()));
            if (level < 1) {
                continue;
            }
            if (p.active != null) {
                active.add(p);
            }
            for (Effect e : p.effects) {
                Effect.Live l = new Effect.Live(p, e, level, module);
                for (Effect.Hook h : e.hooks()) {
                    all.computeIfAbsent(h, x -> new ArrayList<>()).add(l);
                }
                if (e instanceof BodyEffects.Energy) {
                    moreEnergy += l.v(((BodyEffects.Energy) e).max);
                    moreRegen += l.v(((BodyEffects.Energy) e).regen);
                }
            }
        }
        all.forEach((h, list) -> live.put(h, list.toArray(NONE)));
    }

    Effect.Live[] at(Effect.Hook hook) {
        return live.getOrDefault(hook, NONE);
    }

    boolean has(Effect.Hook hook) {
        return live.containsKey(hook);
    }
}
