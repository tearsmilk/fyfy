package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Things around the player, potions and enchanting. */
final class WorldEffects {

    private WorldEffects() {
    }

    /** Sparks where a wanted block is hidden, only he sees them. */
    static final class Sense extends Effect {
        private final Match blocks;
        private final Scale radius;
        private final Scale time;

        Sense(Params p) {
            blocks = p.match("blocks");
            radius = p.scale("radius", 6D);
            time = p.scale("time", 5D);
            if (blocks == null) {
                throw new IllegalArgumentException("blocks is missing");
            }
        }

        @Override
        void use(Live l, Act a) {
            int r = Math.min(12, (int) l.v(radius));
            Block mid = a.player.getEyeLocation().getBlock();
            int top = mid.getWorld().getMaxHeight();
            int floor = l.module.floor(mid.getWorld());
            List<Location> found = new ArrayList<>();
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    Location column = mid.getRelative(x, 0, z).getLocation();
                    if (!mid.getWorld().isChunkLoaded(column.getBlockX() >> 4, column.getBlockZ() >> 4) || !l.module.plugin().sched().owns(column)) {
                        continue;
                    }
                    for (int y = -r; y <= r; y++) {
                        Block b = mid.getRelative(x, y, z);
                        if (b.getY() >= floor && b.getY() < top && x * x + y * y + z * z <= r * r && blocks.test(b.getType().name())) {
                            found.add(b.getLocation().add(0.5, 0.5, 0.5));
                        }
                    }
                }
            }
            found.sort((p, q) -> Double.compare(p.distanceSquared(a.player.getLocation()), q.distanceSquared(a.player.getLocation())));
            l.module.plugin().messages().send(a.player, found.isEmpty() ? "perk.sense-nothing" : "perk.sense", "count", String.valueOf(found.size()));
            show(l, a.player, found.subList(0, Math.min(24, found.size())), (int) Math.min(40, l.v(time) * 2));
        }

        private void show(Live l, Player p, List<Location> spots, int left) {
            if (left <= 0 || spots.isEmpty() || !p.isOnline()) {
                return;
            }
            for (Location s : spots) {
                if (s.getWorld() == p.getWorld() && s.distanceSquared(p.getLocation()) < 900) {
                    // seen through stone: drawn on the way to it, half a block before the eye would lose it
                    p.spawnParticle(Compat.particle("happy_villager"), s, 2, 0.35, 0.35, 0.35, 0);
                    Vector to = s.toVector().subtract(p.getEyeLocation().toVector());
                    if (to.length() > 2) {
                        p.spawnParticle(Compat.particle("end_rod"), p.getEyeLocation().add(to.normalize().multiply(1.6)), 1, 0, 0, 0, 0);
                    }
                }
            }
            l.module.plugin().sched().entityLater(p, () -> show(l, p, spots, left - 1), 10);
        }
    }

    static final class Pull extends Effect {
        private final Scale radius;

        Pull(Params p) {
            radius = p.scale("radius", 8D);
        }

        @Override
        void use(Live l, Act a) {
            double r = Math.min(24, l.v(radius));
            for (Entity e : a.player.getNearbyEntities(r, r, r)) {
                if (e instanceof Item && l.module.plugin().sched().owns(e) && ((Item) e).getPickupDelay() < 200) {
                    Vector v = a.player.getLocation().toVector().subtract(e.getLocation().toVector());
                    e.setVelocity(v.multiply(0.12).setY(Math.min(0.9, 0.25 + v.length() * 0.05)));
                }
            }
            Compat.sound(a.player.getLocation(), "entity.fishing_bobber.retrieve", 0.8f, 0.8f);
        }
    }

    static final class Grow extends Effect {
        private final Match blocks;
        private final Scale radius;
        private final Scale chance;

        Grow(Params p) {
            blocks = p.match("blocks");
            radius = p.scale("radius", 3D);
            chance = p.scale("chance", null);
            if (blocks == null) {
                throw new IllegalArgumentException("blocks is missing");
            }
        }

        @Override
        void tick(Live l, Act a, State s) {
            if (!l.on(a.player, a)) {
                return;
            }
            int r = Math.min(8, (int) l.v(radius));
            Block mid = a.player.getLocation().add(0, 0.3, 0).getBlock();
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    for (int y = -1; y <= 1; y++) {
                        if (ThreadLocalRandom.current().nextDouble() * 100 >= l.v(chance)) {
                            continue;
                        }
                        Block b = mid.getRelative(x, y, z);
                        if (b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4) && l.module.plugin().sched().owns(b.getLocation()) && blocks.test(b.getType().name())) {
                            grow(b);
                        }
                    }
                }
            }
        }

        private static void grow(Block b) {
            if (b.getBlockData() instanceof Ageable) {
                Ageable age = (Ageable) b.getBlockData();
                if (age.getAge() >= age.getMaximumAge()) {
                    return;
                }
                BlockState next = b.getState();
                age.setAge(age.getAge() + 1);
                next.setBlockData(age);
                BlockGrowEvent e = new BlockGrowEvent(b, next);
                Bukkit.getPluginManager().callEvent(e);
                if (e.isCancelled()) {
                    return;
                }
                next.update(true);
            } else if (!b.applyBoneMeal(BlockFace.UP)) {
                return;
            }
            b.getWorld().spawnParticle(Compat.particle("happy_villager"), b.getLocation().add(0.5, 0.5, 0.5), 4, 0.3, 0.3, 0.3, 0);
        }
    }

    static final class Twins extends Effect {
        final Scale chance;

        Twins(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class PotionTime extends Effect {
        final Scale percent;

        PotionTime(Params p) {
            percent = p.scale("percent", null);
        }
    }

    static final class PotionShare extends Effect {
        final Scale percent;
        final Scale radius;

        PotionShare(Params p) {
            percent = p.scale("percent", null);
            radius = p.scale("radius", 6D);
        }
    }

    /** brew-save */
    static final class Chance extends Effect {
        final Scale chance;

        Chance(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class EnchantRefund extends Effect {
        final Scale chance;

        EnchantRefund(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class EnchantBonus extends Effect {
        final Scale chance;

        EnchantBonus(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class AnvilCost extends Effect {
        final Scale percent;

        AnvilCost(Params p) {
            percent = p.scale("percent", null);
        }
    }

}
