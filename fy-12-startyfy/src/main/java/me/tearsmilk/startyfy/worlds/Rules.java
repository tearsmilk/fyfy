package me.tearsmilk.startyfy.worlds;

import org.bukkit.World;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Game rules by any of their names: 1.21.11 has renamed all of them. */
final class Rules {

    /** Old and new name where the new one is not just the old one in small letters. */
    private static final String[][] RENAMED = {
            {"announceAdvancements", "show_advancement_messages"}, {"commandBlocksEnabled", "command_blocks_work"}, {"commandModificationBlockLimit", "max_block_modifications"},
            {"doDaylightCycle", "advance_time"}, {"doEntityDrops", "entity_drops"}, {"doImmediateRespawn", "immediate_respawn"}, {"doInsomnia", "spawn_phantoms"},
            {"doLimitedCrafting", "limited_crafting"}, {"doMobLoot", "mob_drops"}, {"doMobSpawning", "spawn_mobs"}, {"doPatrolSpawning", "spawn_patrols"},
            {"doTileDrops", "block_drops"}, {"doTraderSpawning", "spawn_wandering_traders"}, {"doVinesSpread", "spread_vines"}, {"doWardenSpawning", "spawn_wardens"},
            {"doWeatherCycle", "advance_weather"}, {"maxCommandChainLength", "max_command_sequence_length"}, {"maxCommandForkCount", "max_command_forks"},
            {"minecartMaxSpeed", "max_minecart_speed"}, {"naturalRegeneration", "natural_health_regeneration"}, {"snowAccumulationHeight", "max_snow_accumulation_height"},
            {"spawnRadius", "respawn_radius"}, {"spectatorsGenerateChunks", "spectators_generate_chunks"}};

    private Rules() {}

    /** All spellings, the typed one first. */
    static Set<String> names(String typed) {
        String t = typed.replaceFirst("^minecraft:", "");
        Set<String> out = new LinkedHashSet<>();
        out.add(t);
        for (String[] pair : RENAMED) {
            if (pair[0].equalsIgnoreCase(t) || pair[1].equalsIgnoreCase(t)) {
                out.addAll(Arrays.asList(pair));
            }
        }
        out.add(t.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT));
        StringBuilder camel = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '_' && i + 1 < t.length()) {
                camel.append(Character.toUpperCase(t.charAt(++i)));
            } else {
                camel.append(c);
            }
        }
        out.add(camel.toString());
        return out;
    }

    /** What this server calls it, null = it has no such rule. */
    static String here(World w, String typed) {
        String[] all = w.getGameRules();
        for (String name : names(typed)) {
            for (String g : all) {
                if (g.replaceFirst("^minecraft:", "").equalsIgnoreCase(name)) {
                    return g;
                }
            }
        }
        return null;
    }

    static boolean set(World w, String typed, String value) {
        String name = here(w, typed);
        return name != null && w.setGameRuleValue(name, value);
    }
}
