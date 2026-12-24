package me.tearsmilk.startyfy.worlds;

import java.util.Locale;

/** What a new world is made of. */
enum Kind {
    NORMAL("overworld", "GRASS_BLOCK"),
    NETHER("the_nether", "NETHERRACK"),
    END("the_end", "END_STONE"),
    FLAT("overworld", "SMOOTH_STONE_SLAB"),
    VOID("overworld", "GLASS"),
    LARGE_BIOMES("overworld", "OAK_SAPLING"),
    AMPLIFIED("overworld", "STONE");

    /** Layers of a flat world, from below. */
    static final String FLOOR = "{\"block\":\"minecraft:bedrock\",\"height\":1},{\"block\":\"minecraft:dirt\",\"height\":2},{\"block\":\"minecraft:grass_block\",\"height\":1}";

    final String type;
    final String icon;

    Kind(String type, String icon) {
        this.type = type;
        this.icon = icon;
    }

    /** null = there is no such kind. */
    static Kind of(String typed) {
        try {
            return valueOf(typed.toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The world as a file of a data pack: the only way to a new world on Folia. */
    String json() {
        String generator;
        switch (this) {
            case NETHER:
                generator = noise("nether", "{\"type\":\"minecraft:multi_noise\",\"preset\":\"minecraft:nether\"}");
                break;
            case END:
                generator = noise("end", "{\"type\":\"minecraft:the_end\"}");
                break;
            case FLAT:
                generator = flat(FLOOR, "plains");
                break;
            case VOID:
                generator = flat("", "the_void");
                break;
            default:
                generator = noise(this == NORMAL ? "overworld" : id(), "{\"type\":\"minecraft:multi_noise\",\"preset\":\"minecraft:overworld\"}");
        }
        return "{\"type\":\"minecraft:" + type + "\",\"generator\":" + generator + "}\n";
    }

    private static String noise(String settings, String biomes) {
        return "{\"type\":\"minecraft:noise\",\"settings\":\"minecraft:" + settings + "\",\"biome_source\":" + biomes + "}";
    }

    private static String flat(String layers, String biome) {
        return "{\"type\":\"minecraft:flat\",\"settings\":{\"layers\":[" + layers + "],\"biome\":\"minecraft:" + biome
                + "\",\"features\":false,\"lakes\":false,\"structure_overrides\":[]}}";
    }
}
