package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.arena.Cuboid;
import me.tearsmilk.bossfy.boss.look.Part;
import me.tearsmilk.bossfy.fight.Hit;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;

/** Small things several abilities need. */
final class Kit {

    /** Half the width of the place where one attack happens; the bosses are made for this. */
    static final double WIDE = 22;

    static final int[] SAFE = {92, 255, 122};
    static final int[] DANGER = {255, 60, 48};

    private Kit() {}

    /** Horizontal direction of length one. */
    static Vector flat(Location from, Location to) {
        return flat(to.toVector().subtract(from.toVector()));
    }

    static Vector flat(Vector v) {
        Vector f = new Vector(v.getX(), 0, v.getZ());
        return f.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : f.normalize();
    }

    static Vector turned(Vector v, double degrees) {
        return v.clone().rotateAroundY(Math.toRadians(degrees));
    }

    static double distance(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** The floor under a point, or the point itself where there is none. */
    static Location ground(AbilityContext ctx, Location at) {
        Location f = ctx.floor(at);
        return f == null ? at.clone() : f;
    }

    /** Middle of the arena on the floor, where the boss appears. */
    static Location middle(AbilityContext ctx) {
        Location spot = ctx.arena().bossSpot();
        Location at = ctx.bossAt();
        if (spot == null) {
            return ground(ctx, at);
        }
        Cuboid box = ctx.arena().box;
        spot.setX(middle(box.minX, box.maxX + 1, spot.getX(), at.getX()));
        spot.setZ(middle(box.minZ, box.maxZ + 1, spot.getZ(), at.getZ()));
        return ground(ctx, spot);
    }

    /** On a wide arena not its own middle: such attacks go on around the boss, as near to him as the walls let them. */
    static double middle(double from, double to, double spot, double boss) {
        return !wide(from, to) ? spot : Math.max(from + WIDE, Math.min(to - WIDE, boss));
    }

    private static boolean wide(double from, double to) {
        return to - from > 2 * WIDE + 2;
    }

    /** The part of a side of the arena in which one attack happens: {from, to}; all of it unless it is very long. */
    static double[] part(double from, double to, double middle) {
        return wide(from, to) ? new double[] {Math.max(from, middle - WIDE), Math.min(to, middle + WIDE)} : new double[] {from, to};
    }

    /** Whether an attack on "the whole arena" reaches this place. */
    static boolean reached(AbilityContext ctx, Location middle, Location at) {
        Cuboid box = ctx.arena().box;
        return !wide(box.minX, box.maxX + 1) && !wide(box.minZ, box.maxZ + 1) || distance(middle, at) <= WIDE + 1;
    }

    /** How far an attack on "the whole arena" goes from its middle: to the walls, but not farther than anybody can run. */
    static double reach(AbilityContext ctx) {
        return reach(ctx.arena().box);
    }

    static double reach(Cuboid box) {
        return Math.min(WIDE, Math.max(box.maxX - box.minX, box.maxZ - box.minZ) / 2D + 1);
    }

    /** Height of the feet above the floor below them; a jump gives up to 1.25. */
    static double lift(AbilityContext ctx, Player p) {
        Location f = ctx.floor(p.getLocation());
        return f == null ? 20 : p.getLocation().getY() - f.getY();
    }

    static boolean near(Player p, Location at, double radius) {
        return distance(p.getLocation(), at) <= radius && Math.abs(p.getLocation().getY() - at.getY()) < 3;
    }

    /** Health of a thing for the number of players that fight now: half more for each further one. */
    static double tough(AbilityContext ctx, double health) {
        return health * (1 + 0.5 * Math.max(0, ctx.targets().size() - 1));
    }

    /** How far one can see from here in this direction before a block is in the way. */
    static double sight(Location from, Vector way, double length) {
        RayTraceResult r = from.getWorld().rayTraceBlocks(from, way, length, FluidCollisionMode.NEVER, true);
        return r == null ? length : r.getHitPosition().distance(from.toVector());
    }

    /** No block between the two points. */
    static boolean open(Location from, Location to) {
        Vector v = to.toVector().subtract(from.toVector());
        double d = v.length();
        return d < 0.1 || sight(from, v, d) >= d - 0.05;
    }

    static void burst(AbilityContext ctx, Area area, String particle, String sound) {
        ctx.sound(area.center, sound, 1.5f, 0.8f + ctx.random().nextFloat() * 0.3f);
        area.fill(2.5).forEach(l -> ctx.particle(particle, l.add(0, 0.3, 0), 1, 0.2, 0));
    }

    /** For so long the boss stands dazed and every hit on it counts this many times. */
    static void expose(AbilityContext ctx, int ticks, double factor) {
        if (ticks <= 0) {
            return;
        }
        ctx.hold(ticks);
        ctx.busy(ticks);
        ctx.sound(ctx.bossAt(), "block.anvil.land", 1.2f, 0.7f);
        Hit.Filter filter = hit -> {
            hit.damage *= factor;
            ctx.particle("crit", ctx.boss().middle(), 8, 0.4, 0.2);
        };
        ctx.fight().addFilter(filter);
        ctx.onClose(() -> ctx.fight().removeFilter(filter));
        ctx.repeat(5, ticks / 5, i -> {
            double a = i * 0.8;
            Location top = ctx.boss().middle().add(Math.cos(a) * 0.6, 1, Math.sin(a) * 0.6);
            ctx.dust(top, new int[] {255, 221, 87}, 2);
        });
        ctx.later(ticks, () -> ctx.fight().removeFilter(filter));
    }

    /** A thing in the air that is removed with the cast. Null when it cannot be shown. */
    static Part part(AbilityContext ctx, Part.Skin skin, Location at) {
        return Part.make(skin, at, type -> ctx.prop(at, type));
    }

    /** Short words in the middle of the screen of one player. */
    static void title(AbilityContext ctx, Player p, String text, int ticks) {
        if (!text.isEmpty() && ctx.fight().canTarget(p)) {
            p.sendTitle(Messages.format(p, text), "", 3, ticks, 5);
        }
    }

    static List<Player> shuffled(AbilityContext ctx) {
        List<Player> all = ctx.targets();
        java.util.Collections.shuffle(all, ctx.random());
        return all;
    }

}
