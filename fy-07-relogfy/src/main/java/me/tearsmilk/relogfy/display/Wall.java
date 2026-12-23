package me.tearsmilk.relogfy.display;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.combat.Tag;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The border of a safe region, drawn with glass that exists only for one player. */
public final class Wall {

    private static final int BELOW = 1;
    private static final int ABOVE = 3;
    /** Regions change rarely: a step to the next block asks only about the new row. */
    private static final long MEMORY_MILLIS = 2000L;

    private static final class Shown {
        World world;
        BlockVector around;
        Set<BlockVector> blocks = new HashSet<>();
        /** What WorldGuard said about the blocks around: layer, x, z. Null when there are no regions here. */
        boolean[][][] safe;
        Settings rules;
        long asked;
    }

    private final RelogFyPlugin plugin;
    private final Map<UUID, Shown> shown = new ConcurrentHashMap<>();

    public Wall(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param force redraw even when the player has not changed his block (the client may have erased the glass) */
    public void update(Player player, boolean force) {
        Settings s = plugin.settings();
        if (!s.regions || !s.wall || !plugin.zones().available() || player.hasPermission("relogfy.bypass.regions")) {
            return;
        }
        Location at = player.getLocation();
        BlockVector around = new BlockVector(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        Shown old = shown.get(player.getUniqueId());
        if (!force && old != null && old.world == at.getWorld() && old.around.equals(around)) {
            return;
        }
        Shown now = new Shown();
        now.world = at.getWorld();
        now.around = around;
        if (!plugin.restrictions().safe(s, at)) {
            find(s, now, old, around);
        }
        if (old != null) {
            for (BlockVector b : old.blocks) {
                if (old.world != now.world || !now.blocks.contains(b)) {
                    restore(player, old.world, b);
                }
            }
        }
        BlockData glass = s.wallMaterial.createBlockData();
        for (BlockVector b : now.blocks) {
            if (force || old == null || old.world != now.world || !old.blocks.contains(b)) {
                player.sendBlockChange(b.toLocation(now.world), glass);
            }
        }
        shown.put(player.getUniqueId(), now);
    }

    private void find(Settings s, Shown out, Shown old, BlockVector c) {
        int r = s.wallRadius;
        int size = r * 2 + 3; // one more on each side to know the neighbours
        if (!plugin.zones().near(out.world, c.getBlockX(), c.getBlockY(), c.getBlockZ(), r + 1, BELOW, ABOVE)) {
            return;
        }
        long now = Tag.now();
        boolean[][][] known = old != null && old.world == out.world && old.rules == s && now - old.asked < MEMORY_MILLIS ? old.safe : null;
        out.asked = known == null ? now : old.asked;
        out.rules = s;
        out.safe = new boolean[BELOW + ABOVE + 1][size][size];
        for (int dy = -BELOW; dy <= ABOVE; dy++) {
            int y = c.getBlockY() + dy;
            boolean[][] safe = out.safe[dy + BELOW];
            boolean any = false;
            for (int i = 0; i < size; i++) {
                for (int j = 0; j < size; j++) {
                    int layer = known == null ? -1 : dy + BELOW + c.getBlockY() - old.around.getBlockY();
                    int row = known == null ? -1 : i + c.getBlockX() - old.around.getBlockX();
                    int column = known == null ? -1 : j + c.getBlockZ() - old.around.getBlockZ();
                    safe[i][j] = layer >= 0 && layer < known.length && row >= 0 && row < size && column >= 0 && column < size
                            ? known[layer][row][column] : plugin.restrictions().safe(s, new Location(out.world,
                            c.getBlockX() + i - r - 1 + 0.5D, y, c.getBlockZ() + j - r - 1 + 0.5D));
                    any |= safe[i][j];
                }
            }
            if (!any) {
                continue;
            }
            for (int i = 1; i < size - 1; i++) {
                for (int j = 1; j < size - 1; j++) {
                    if (!safe[i][j] || safe[i - 1][j] && safe[i + 1][j] && safe[i][j - 1] && safe[i][j + 1]) {
                        continue;
                    }
                    int x = c.getBlockX() + i - r - 1;
                    int z = c.getBlockZ() + j - r - 1;
                    Location at = new Location(out.world, x, y, z);
                    if (out.world.isChunkLoaded(x >> 4, z >> 4) && plugin.sched().owns(at) && at.getBlock().isPassable()) {
                        out.blocks.add(new BlockVector(x, y, z));
                    }
                }
            }
        }
    }

    private void restore(Player player, World world, BlockVector b) {
        if (world != player.getWorld()) {
            return;
        }
        Location at = b.toLocation(world);
        if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return; // the client gets the real blocks with the chunk
        }
        if (plugin.sched().owns(at)) {
            player.sendBlockChange(at, at.getBlock().getBlockData());
        } else {
            plugin.sched().regionLater(at, () -> {
                BlockData real = at.getBlock().getBlockData();
                plugin.sched().run(player, () -> player.sendBlockChange(at, real));
            }, 1L);
        }
    }

    public void clear(Player player) {
        Shown old = shown.remove(player.getUniqueId());
        if (old != null) {
            for (BlockVector b : old.blocks) {
                restore(player, old.world, b);
            }
        }
    }

    /** How many glass blocks the player sees now. */
    public int size(UUID player) {
        Shown s = shown.get(player);
        return s == null ? 0 : s.blocks.size();
    }
}
