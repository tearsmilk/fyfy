package me.tearsmilk.volcanofy.util;

import org.bukkit.Bukkit;
import org.bukkit.block.data.BlockData;

/** Reads block states written by an older server version. The world is converted on an upgrade, our files are not. */
public final class BlockNames {

    private static final String[][] RENAMED = {{"grass", "short_grass"}, {"grass_path", "dirt_path"}, {"chain", "iron_chain"}};

    private BlockNames() {}

    /** @return the same state under its present name, or null when there is none */
    public static String renamed(String state) {
        int end = state.indexOf('[');
        String name = (end < 0 ? state : state.substring(0, end)).replace("minecraft:", "");
        String rest = end < 0 ? "" : state.substring(end);
        for (String[] r : RENAMED) {
            if (r[0].equals(name)) {
                return "minecraft:" + r[1] + rest;
            }
        }
        if (name.equals("cauldron") && !rest.isEmpty()) { // 1.17: the water got a block of its own
            return rest.equals("[level=0]") ? "minecraft:cauldron" : "minecraft:water_cauldron" + rest;
        }
        return null;
    }

    /** @return null when this server does not know the block */
    public static BlockData data(String state) {
        try {
            return Bukkit.createBlockData(state);
        } catch (IllegalArgumentException e) {
            String now = renamed(state);
            try {
                return now == null ? null : Bukkit.createBlockData(now);
            } catch (IllegalArgumentException again) {
                return null;
            }
        }
    }
}
