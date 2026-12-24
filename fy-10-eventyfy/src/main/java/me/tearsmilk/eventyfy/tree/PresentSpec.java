package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.util.Params;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/** The block "presents:" of a tree: how many fall, what is in them, the big one, snow, bells and lights. Immutable. */
public final class PresentSpec {

    /** One sort of presents. */
    public static final class Tier {
        /** For the texts "present.tier.ID". */
        public final String id;
        public final double weight;
        /** Table of loot.yml. */
        public final String loot;
        public final int rolls;
        /** Hits until it bursts, of all players together. */
        public final int hits;
        /** What stands on the ground, "A|B" for older servers. The big one: its paper. */
        public final String block;
        /** What is seen in the air. The big one: its ribbon. */
        public final String fly;
        public final int[] color;
        /** Everybody hears of it. */
        public final boolean special;

        Tier(String id, Params p, double weight, String loot, int rolls, int hits, String block, String second, String fly, String color, boolean special) {
            this.id = id;
            this.weight = p.number("weight", weight, 0, 1e6);
            this.loot = p.string("loot", loot).toLowerCase(Locale.ROOT);
            this.rolls = p.integer("rolls", rolls, 1, 50);
            double seconds = p.number("open-seconds", -1, -1, 300); // older files: they were opened by waiting
            this.hits = p.integer("hits", seconds < 0 || id.equals("big") ? hits : hits(seconds), 1, 100000);
            this.block = p.string("block", block);
            this.fly = p.string(second, fly);
            this.color = p.color("color", color);
            this.special = p.flag("special", special);
        }
    }

    /** What feels like waiting so long: 3 seconds - 3 hits, 5 - 6, 8 - 12. */
    static int hits(double seconds) {
        double h = seconds <= 3 ? seconds : seconds <= 5 ? 3 + (seconds - 3) * 1.5 : 6 + (seconds - 5) * 2;
        return (int) Math.max(1, Math.round(h));
    }

    public final int waves;
    /** Presents: amount + amountPerPlayer * players, but not more than amountMax and not more than there is room for. */
    public final double amount;
    public final double amountPerPlayer;
    public final int amountMax;
    /** Fall when the waves are over. */
    public final int last;
    /** Ticks a closed present stays. */
    public final int life;
    /** The loot jumps out for everybody, or whoever hits last gets it. */
    public final boolean burst;
    /** Ticks between two hits of one player. */
    public final int cooldown;
    /** Ticks without a hit after which a present is whole again, 0 = never. */
    public final int heal;
    public final List<Tier> tiers;

    /** Part of the trees with a big present, 0..100. */
    public final double bigChance;
    public final Tier big;
    /** The big one: more hits for every player near it after the first. */
    public final int hitsPerPlayer;
    public final String bow;

    /** 0 = none. */
    public final double snow;
    public final double bells;
    /** Ticks between two notes. */
    public final int beat;
    /** Half tones of a note block, 0..24, null = pause. */
    public final List<Integer> melody;
    /** Ticks between two looks of the lamps, 0 = they do not blink. */
    public final int blink;
    public final boolean beam;

    private PresentSpec(Params p) {
        waves = p.integer("waves", 6, 1, 50);
        amount = p.number("amount", 14, 0, 300);
        amountPerPlayer = p.number("amount-per-player", 3, 0, 100);
        amountMax = p.integer("amount-max", 80, 0, 300);
        last = p.integer("last", 4, 0, 100);
        life = Math.max(100, p.ticks("life-seconds", 90, 3600));
        burst = p.choice("give", "burst", "burst", "opener").equals("burst");
        cooldown = Math.max(2, p.ticks("hit-cooldown", 0.25, 60)); // a click and the swing of the arm are one hit
        heal = p.ticks("heal-seconds", 0, 3600);
        p.leave("radius"); // older files: how far one could go while waiting

        Params all = p.child("tiers");
        List<Tier> found = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>(all.raw().getKeys(false));
        if (ids.isEmpty()) {
            ids.addAll(Arrays.asList("common", "rare", "epic"));
        }
        for (String key : ids) {
            String id = key.toLowerCase(Locale.ROOT);
            Params t = all.child(key);
            found.add(id.equals("epic") ? new Tier(id, t, 8, "tree_epic", 4, 12, "PURPLE_SHULKER_BOX", "fly", "PURPLE_WOOL", "#D98CFF", true)
                    : id.equals("rare") ? new Tier(id, t, 27, "tree_rare", 3, 6, "LIGHT_BLUE_SHULKER_BOX", "fly", "LIGHT_BLUE_WOOL", "#5BC8FF", false)
                    : new Tier(id, t, 65, "tree_common", 2, 3, "CHEST", "fly", "RED_WOOL", "#FF5A5A", false));
            t.finish();
        }
        all.finish();
        tiers = Collections.unmodifiableList(found);

        Params b = p.child("big");
        bigChance = b.number("chance", 100, 0, 100);
        big = new Tier("big", b, 1, "tree_big", 5, 60, "RED_WOOL", "ribbon", "GOLD_BLOCK", "#FFC94D", true);
        hitsPerPlayer = b.integer("hits-per-player", 15, 0, 10000);
        bow = b.string("bow", "LANTERN");
        b.finish();

        snow = p.number("snow", 1, 0, 5);
        Params s = p.child("bells");
        bells = s.number("volume", 0.5, 0, 4);
        beat = Math.max(2, s.ticks("beat-seconds", 0.3, 10));
        String notes = s.string("melody", "7 - 11 14 - 11 9 - 12 - 7 - - - 6 - 9 14 - 12 11 - 7 - - - - - - -");
        List<Integer> read = new ArrayList<>();
        for (String n : notes.trim().split("\\s+")) {
            if (n.matches("\\d{1,2}") && Integer.parseInt(n) <= 24) {
                read.add(Integer.parseInt(n));
            } else {
                if (!n.equals("-")) {
                    s.problem("'melody' is made of numbers from 0 to 24 and - for a pause, found '" + n + "'");
                }
                read.add(null);
            }
        }
        melody = Collections.unmodifiableList(read);
        s.finish();
        blink = p.ticks("blink-seconds", 0.8, 60);
        beam = p.flag("star-beam", true);
    }

    /** Never throws; mistakes go to p.problem(). The caller calls p.finish(). */
    public static PresentSpec read(Params p) {
        return new PresentSpec(p);
    }

    /** All loot tables it takes from. */
    public Collection<String> tables() {
        Set<String> out = new LinkedHashSet<>();
        tiers.forEach(t -> out.add(t.loot));
        out.add(big.loot);
        return out;
    }

    /** Part of the presents that are of this tier, 0..1. */
    public double share(Tier tier) {
        double all = tiers.stream().mapToDouble(t -> t.weight).sum();
        return all <= 0 ? 0 : tier.weight / all;
    }

    /** By weight. Null when all weights are 0. */
    Tier pick(Random random) {
        double left = random.nextDouble() * tiers.stream().mapToDouble(t -> t.weight).sum();
        for (Tier t : tiers) {
            left -= t.weight;
            if (left < 0) {
                return t;
            }
        }
        return null;
    }
}
