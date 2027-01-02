package me.tearsmilk.startyfy.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

/**
 * Questions about claims for other plugins. Every method may be called from any thread.
 * Without the module of claims everything is free land.
 */
public final class ClaimsApi {

    /** The answers; set by the plugin itself. */
    public interface Source {
        ClaimInfo at(Location at);

        boolean may(Player player, Location at, String flag);

        Collection<ClaimInfo> of(UUID owner);

        default boolean touched(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            return false;
        }

        default int damage(org.bukkit.block.Block block, int amount) {
            return -1;
        }

        default int durability(org.bukkit.block.Block block) {
            return -1;
        }

        default boolean hiddenFromBaseSearch(Location at) {
            return false;
        }
    }

    private static volatile Source source;

    private ClaimsApi() {}

    public static void source(Source next) {
        source = next;
    }

    /** The claim that decides here, or null. */
    public static ClaimInfo getClaim(Location at) {
        Source s = source;
        return s == null ? null : s.at(at);
    }

    /** Whether the player may break and place blocks here. */
    public static boolean canBuild(Player player, Location at) {
        return can(player, at, "build");
    }

    /** @param flag as in /rg flag: build, use, chests, animals, vehicles, entry, pvp... An unknown one is never allowed. */
    public static boolean can(Player player, Location at, String flag) {
        Source s = source;
        return s == null || s.may(player, at, flag);
    }

    public static Collection<ClaimInfo> getClaimsOf(UUID owner) {
        Source s = source;
        return s == null ? Collections.emptyList() : s.of(owner);
    }

    /** Whether any claim touches this box, both corners included. The default claim of the world does not count. Any thread. */
    public static boolean isClaimed(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        Source s = source;
        return s != null && world != null && s.touched(world, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * For special explosives (C4, a blast wave): takes durability from a strong claim block (the protected and the unique
     * ones). Ordinary explosions, mobs, pistons and fire never touch claim blocks. At 0 the block and its claim are gone.
     * Call it on the thread that owns the block.
     *
     * @return what the block still holds out, 0 = it broke now (the claim is gone, the block dropped as a claim item), -1 = no claim block with a durability here
     */
    public static int damageClaimBlock(org.bukkit.block.Block block, int amount) {
        Source s = source;
        return s == null || block == null ? -1 : s.damage(block, amount);
    }

    /** What a strong claim block still holds out, -1 = no claim block with a durability here. Any thread. */
    public static int getClaimBlockDurability(org.bukkit.block.Block block) {
        Source s = source;
        return s == null || block == null ? -1 : s.durability(block);
    }

    /** Whether a search for bases (/rtp base and the like) must leave out the claim here: the unique claim blocks ask for it. Any thread. */
    public static boolean isHiddenFromBaseSearch(Location at) {
        Source s = source;
        return s != null && at != null && s.hiddenFromBaseSearch(at);
    }
}
