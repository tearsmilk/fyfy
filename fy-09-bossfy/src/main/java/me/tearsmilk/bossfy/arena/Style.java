package me.tearsmilk.bossfy.arena;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The looks of the ready-made arena. All of them have the same shape, only the blocks differ: "NEW|OLD" where a
 * version may not know the first one. The name players see is "arena.style-ID" in the messages.
 */
public enum Style {

    /** Black stone with warm lamps. Arenas from before there were styles look like this. */
    CLASSIC("BLACKSTONE", "POLISHED_BLACKSTONE_BRICKS", "CRACKED_POLISHED_BLACKSTONE_BRICKS", "CHISELED_POLISHED_BLACKSTONE",
            "GILDED_BLACKSTONE", "POLISHED_BASALT", "SHROOMLIGHT",
            "POLISHED_BLACKSTONE_BRICKS", "CRACKED_POLISHED_BLACKSTONE_BRICKS", "POLISHED_BASALT", "POLISHED_BLACKSTONE_BRICK_SLAB",
            "POLISHED_BLACKSTONE_BRICKS", "GILDED_BLACKSTONE", "LANTERN"),
    /** Deep slate and dark sea stone, blue bands, cold light. */
    ABYSS("DEEPSLATE|BLACKSTONE", "DARK_PRISMARINE", "PRISMARINE_BRICKS", "LAPIS_BLOCK",
            "LAPIS_BLOCK", "CYAN_TERRACOTTA", "SEA_LANTERN",
            "DEEPSLATE_BRICKS|POLISHED_BLACKSTONE_BRICKS", "CRACKED_DEEPSLATE_BRICKS|CRACKED_POLISHED_BLACKSTONE_BRICKS", "BLUE_TERRACOTTA", "DARK_PRISMARINE_SLAB",
            "DARK_PRISMARINE", "LAPIS_BLOCK", "SOUL_LANTERN"),
    /** Light and red sandstone with gold. */
    DESERT("SANDSTONE", "SMOOTH_SANDSTONE", "CUT_SANDSTONE", "CUT_RED_SANDSTONE",
            "GOLD_BLOCK", "ORANGE_TERRACOTTA", "SHROOMLIGHT",
            "CUT_RED_SANDSTONE", "RED_SANDSTONE", "TERRACOTTA", "CUT_RED_SANDSTONE_SLAB",
            "CUT_SANDSTONE", "GOLD_BLOCK", "LANTERN");

    final String base;
    final String floor;
    /** Strewn in between, so that a large surface is not one colour. */
    final String floorMixed;
    final String ring;
    final String heart;
    final String ray;
    final String lamp;
    final String wall;
    final String wallMixed;
    final String band;
    final String slab;
    final String pillar;
    final String capital;
    final String lantern;

    Style(String... blocks) {
        base = blocks[0];
        floor = blocks[1];
        floorMixed = blocks[2];
        ring = blocks[3];
        heart = blocks[4];
        ray = blocks[5];
        lamp = blocks[6];
        wall = blocks[7];
        wallMixed = blocks[8];
        band = blocks[9];
        slab = blocks[10];
        pillar = blocks[11];
        capital = blocks[12];
        lantern = blocks[13];
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Style s : values()) {
            out.add(s.id());
        }
        return out;
    }

    /** Null when there is none with this name; "random" is any of them. */
    public static Style of(String id) {
        if ("random".equalsIgnoreCase(id)) {
            return values()[ThreadLocalRandom.current().nextInt(values().length)];
        }
        return Arrays.stream(values()).filter(s -> s.id().equalsIgnoreCase(id)).findFirst().orElse(null);
    }
}
