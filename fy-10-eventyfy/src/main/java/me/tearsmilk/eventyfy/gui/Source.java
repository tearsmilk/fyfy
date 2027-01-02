package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.tree.PresentSpec;
import me.tearsmilk.eventyfy.util.Messages;

import java.util.ArrayList;
import java.util.List;

/** One list of loot a kind takes from, and how the menus call it. */
final class Source {

    final String table;
    /** For the page of the kind, raw, with {percent}. */
    final String line;
    /** For the loot editor, after the name of the kind; empty for the main list of a volcano. */
    final String mark;

    private Source(String table, String line, String mark) {
        this.table = table;
        this.line = line;
        this.mark = mark;
    }

    static List<Source> of(EventyFyPlugin plugin, VolcanoKind k) {
        Messages m = plugin.messages();
        List<Source> out = new ArrayList<>();
        if (k.eruption != null) {
            out.add(new Source(k.eruption.loot, m.plain("gui.kind.from-loot"), ""));
            if (k.eruption.heartChance > 0) {
                out.add(new Source(k.eruption.heartLoot, m.plain("gui.kind.from-heart"), m.plain("gui.tables.heart")));
            }
            return out;
        }
        for (PresentSpec.Tier tier : k.presents.tiers) {
            if (tier.weight > 0) {
                out.add(present(m, "gui.kind.from-present", "gui.tables.present", tier));
            }
        }
        if (k.presents.bigChance > 0) {
            out.add(present(m, "gui.kind.from-big", "gui.tables.big", k.presents.big));
        }
        return out;
    }

    private static Source present(Messages m, String line, String mark, PresentSpec.Tier tier) {
        String name = m.raw("present.tier." + tier.id, tier.id); // a tier of the owner may have no name in the texts
        return new Source(tier.loot, m.plain(line).replace("{tier}", name), m.plain(mark).replace("{tier}", name));
    }
}
