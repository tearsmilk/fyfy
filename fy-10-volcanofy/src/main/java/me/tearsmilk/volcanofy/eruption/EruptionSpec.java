package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.util.Params;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The block "eruption:" of a kind: loot table, waves, dangers, heart. Immutable. */
public final class EruptionSpec {

    /** Table of loot.yml. */
    public final String loot;
    public final Scatter.Pattern pattern;
    public final int waves;
    /** Pieces of loot: amount + amountPerPlayer * players, but not more than amountMax. */
    public final double amount;
    public final double amountPerPlayer;
    public final int amountMax;
    /** Pieces thrown when everything else is over. */
    public final int lastLoot;
    /** How high over the crater things fly. */
    public final double height;
    /** Particle behind a piece of loot. */
    public final String trail;

    public final double bombs;
    public final double bombsPerPlayer;
    public final int bombsMax;
    public final double bombDamage;
    public final double bombRadius;
    /** Ticks the mark is seen before the bomb falls. */
    public final int bombWarning;
    public final String bombBlock;
    public final double bombPush;
    public final int bombBurn;

    public final int ashClouds;
    public final double ashRadius;
    public final List<String> ashEffects;

    public final int streams;
    public final double streamDamage;
    public final int streamBurn;
    public final int streamTicks;

    /** Part of the volcanoes that leave a heart, 0..100. */
    public final double heartChance;
    public final String heartLoot;
    public final int heartRolls;
    public final String heartItem;

    private EruptionSpec(Params p) {
        loot = p.string("loot", "common").toLowerCase(Locale.ROOT);
        String form = p.string("pattern", "burst");
        Scatter.Pattern found = Scatter.Pattern.of(form);
        if (found == null) {
            p.problem("'pattern' must be one of burst, ring, spiral, jets, halves, found '" + form + "'");
            found = Scatter.Pattern.BURST;
        }
        pattern = found;
        waves = p.integer("waves", 5, 1, 50);
        amount = p.number("amount", 20, 0, 300);
        amountPerPlayer = p.number("amount-per-player", 4, 0, 100);
        amountMax = p.integer("amount-max", 100, 0, 400);
        lastLoot = p.integer("last-loot", 5, 0, 100);
        height = p.number("height", 14, 3, 60);
        trail = p.string("trail", "flame");

        Params b = p.child("bombs");
        bombs = b.number("amount", 5, 0, 100);
        bombsPerPlayer = b.number("per-player", 1, 0, 20);
        bombsMax = b.integer("max", 25, 0, 100);
        bombDamage = b.number("damage", 8, 0, 1000);
        bombRadius = b.number("radius", 3, 1, 10);
        bombWarning = Math.max(20, b.ticks("warning", 2.5, 20));
        bombBlock = b.string("block", "MAGMA_BLOCK");
        bombPush = b.number("push", 0.8, 0, 4);
        bombBurn = b.ticks("burn", 3, 60);
        b.finish();

        Params a = p.child("ash");
        ashClouds = a.integer("clouds", 1, 0, 6);
        ashRadius = a.number("radius", 6, 2, 16);
        List<String> effects = a.lines("effects");
        ashEffects = effects.isEmpty() ? new ArrayList<>(Arrays.asList("blindness 1", "slowness 1")) : effects;
        a.finish();

        Params s = p.child("streams");
        streams = s.integer("amount", 3, 0, 12);
        streamDamage = s.number("damage", 3, 0, 1000);
        streamBurn = s.ticks("burn", 4, 60);
        streamTicks = Math.max(40, s.ticks("seconds", 14, 300));
        s.finish();

        Params h = p.child("heart");
        heartChance = h.number("chance", 100, 0, 100);
        heartLoot = h.string("loot", "heart").toLowerCase(Locale.ROOT);
        heartRolls = h.integer("rolls", 3, 1, 50);
        heartItem = h.string("item", "MAGMA_CREAM glow");
        h.finish();
    }

    /** Never throws; mistakes go to p.problem(). The caller calls p.finish(). */
    public static EruptionSpec read(Params p) {
        return new EruptionSpec(p);
    }
}
