package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lava running down the slope. The players see it and it burns them, but there is no such block in the world:
 * it cannot flow away, set anything on fire, be put into a bucket or stay behind after a crash.
 */
final class Stream {

    private static final int STEP = 4;
    private static final double SIGHT = 80;

    private final Eruption home;
    /** {x, y of the ground block, z} from the crater down. */
    private final List<int[]> path;
    private final int start;
    private final int end;
    private final BlockData bed;
    private final BlockData lava;
    /** The part of the path that is covered: from (inclusive), to (exclusive). */
    private int from;
    private int to;
    private final Set<UUID> watching = new HashSet<>();

    Stream(Eruption home, List<int[]> path, int now, int lastTicks) {
        this.home = home;
        this.path = path;
        this.start = now;
        this.end = now + lastTicks;
        this.bed = Material.MAGMA_BLOCK.createBlockData();
        this.lava = Material.LAVA.createBlockData();
        ((Levelled) lava).setLevel(5);
    }

    boolean isAt(List<int[]> other) {
        return !other.isEmpty() && java.util.Arrays.equals(other.get(0), path.get(0));
    }

    boolean over() {
        return from >= path.size();
    }

    void tick(int now, List<Player> near) {
        if ((now - start) % STEP == 0) {
            if (to < path.size() && now < end) {
                send(path.get(to++), near, true);
            }
            if (now >= end && from < path.size()) { // it dries up from above, the lower end last
                int[] c = path.get(from++);
                if (from <= to) {
                    send(c, near, false);
                    home.dust("large_smoke", new Location(home.place.world, c[0] + 0.5, c[1] + 1.2, c[2] + 0.5), 2, 0.2, 0.01);
                } else {
                    from = path.size(); // it had not come further
                }
            }
        }
        if (over()) {
            return;
        }
        if (now % 20 == 0) {
            greet(near);
        }
        if (now % 5 == 0 && to > from) {
            int[] c = path.get(from + home.random.nextInt(to - from));
            home.dust("lava", new Location(home.place.world, c[0] + 0.5, c[1] + 1.1, c[2] + 0.5), 1, 0.2, 0);
        }
        if (now % 10 == 0) {
            burn(near);
        }
        if (now % 40 == 0 && to > from) {
            int[] c = path.get(to - 1);
            Compat.sound(new Location(home.place.world, c[0], c[1] + 1, c[2]), "block.lava.ambient", 1f, 0.8f);
        }
    }

    boolean covers(Location l) {
        for (int i = from; i < to; i++) {
            int[] c = path.get(i);
            if (c[0] == l.getBlockX() && c[2] == l.getBlockZ() && l.getY() > c[1] + 0.4 && l.getY() < c[1] + 1.9) {
                return true;
            }
        }
        return false;
    }

    private void burn(List<Player> near) {
        for (Player p : near) {
            if (covers(p.getLocation())) {
                home.hurt(p, home.spec.streamDamage, home.spec.streamBurn, true, "stream");
            }
        }
    }

    /** Whoever has just come close, or came back, does not know about the lava yet. */
    private void greet(List<Player> near) {
        Set<UUID> here = new HashSet<>();
        for (Player p : near) {
            int[] c = path.get(from);
            if (Math.hypot(p.getLocation().getX() - c[0], p.getLocation().getZ() - c[2]) < SIGHT) {
                here.add(p.getUniqueId());
                if (!watching.contains(p.getUniqueId())) {
                    for (int i = from; i < to; i++) {
                        send(p, path.get(i), true);
                    }
                }
            }
        }
        watching.clear();
        watching.addAll(here);
    }

    private void send(int[] c, List<Player> near, boolean hot) {
        near.forEach(p -> send(p, c, hot));
    }

    private void send(Player p, int[] c, boolean hot) {
        World w = home.place.world;
        if (!p.getWorld().equals(w)) {
            return;
        }
        Block under = w.getBlockAt(c[0], c[1], c[2]);
        Block over = w.getBlockAt(c[0], c[1] + 1, c[2]);
        p.sendBlockChange(under.getLocation(), hot && under.getType().isOccluding() ? bed : under.getBlockData());
        p.sendBlockChange(over.getLocation(), hot && over.isPassable() && !over.isLiquid() ? lava : over.getBlockData());
    }

    /** Nobody sees it any more. Region thread. */
    void end(List<Player> near) {
        for (int i = from; i < to; i++) {
            send(path.get(i), near, false);
        }
        from = path.size();
        to = from;
    }
}
