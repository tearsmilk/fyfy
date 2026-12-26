package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The section "when" of an effect: all of it must be true. Something that is not known now (no enemy, no block) is false. */
public final class When {

    static final When ALWAYS = new When(new ArrayList<>());

    private final List<Predicate<Act>> tests;

    private When(List<Predicate<Act>> tests) {
        this.tests = tests;
    }

    static When parse(Map<?, ?> source, Map<String, List<String>> groups) {
        Params p = new Params(source, groups);
        List<Predicate<Act>> t = new ArrayList<>();
        Match tool = p.match("tool");
        Match blocks = p.match("blocks");
        Match target = p.match("target");
        Match cause = p.match("cause");
        Match world = p.match("world");
        if (tool != null) {
            t.add(a -> tool.test(a.tool == null ? "AIR" : a.tool.getType().name()));
        }
        if (blocks != null) {
            t.add(a -> a.material != null && blocks.test(a.material.name()));
        }
        if (target != null) {
            t.add(a -> a.target != null && target.test(a.target.getType().name()));
        }
        if (cause != null) {
            t.add(a -> a.cause != null && cause.test(a.cause));
        }
        if (world != null) {
            t.add(a -> world.test(a.player.getWorld().getName().toUpperCase(java.util.Locale.ROOT)));
        }
        flag(p, t, "shot", a -> a.shot);
        flag(p, t, "sneak", a -> a.player.isSneaking());
        flag(p, t, "sprint", a -> a.player.isSprinting());
        flag(p, t, "water", a -> a.player.getLocation().getBlock().isLiquid());
        flag(p, t, "burning", a -> a.player.getFireTicks() > 0);
        flag(p, t, "night", a -> a.player.getWorld().getTime() >= 13000 && a.player.getWorld().getTime() < 23000);
        flag(p, t, "air", a -> !((LivingEntity) a.player).isOnGround());
        flag(p, t, "behind", a -> a.target != null && behind(a.player, a.target));
        flag(p, t, "roof", a -> {
            Location at = a.player.getEyeLocation();
            return at.getBlockY() < at.getWorld().getHighestBlockYAt(at) || at.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER;
        });
        number(p, t, "light-below", (a, n) -> a.player.getEyeLocation().getBlock().getLightLevel() < n);
        number(p, t, "y-below", (a, n) -> a.player.getLocation().getY() < n);
        number(p, t, "y-above", (a, n) -> a.player.getLocation().getY() > n);
        number(p, t, "health-below", (a, n) -> health(a.player) < n);
        number(p, t, "health-above", (a, n) -> health(a.player) > n);
        number(p, t, "target-health-below", (a, n) -> a.target != null && health(a.target) < n);
        number(p, t, "target-health-above", (a, n) -> a.target != null && health(a.target) > n);
        number(p, t, "far", (a, n) -> distance(a) >= n);
        number(p, t, "near", (a, n) -> distance(a) >= 0 && distance(a) <= n);
        if (!p.unknown().isEmpty()) {
            throw new IllegalArgumentException("when: " + p.unknown() + " is not known, possible: " + String.join(", ", p.known()));
        }
        return new When(t);
    }

    private interface One {
        boolean test(Act a);
    }

    private interface Number {
        boolean test(Act a, double n);
    }

    private static void flag(Params p, List<Predicate<Act>> t, String key, One test) {
        boolean wanted = p.flag(key);
        if (p.has(key)) {
            t.add(a -> test.test(a) == wanted);
        }
    }

    private static void number(Params p, List<Predicate<Act>> t, String key, Number test) {
        double n = p.scale(key, 0D).at(1, 1);
        if (p.has(key)) {
            t.add(a -> test.test(a, n));
        }
    }

    /** In percent. */
    private static double health(LivingEntity e) {
        return e.getHealth() * 100 / Math.max(1, Compat.attribute(e, "MAX_HEALTH"));
    }

    private static double distance(Act a) {
        return a.target == null || a.target.getWorld() != a.player.getWorld() ? -1 : a.target.getLocation().distance(a.player.getLocation());
    }

    private static boolean behind(Player p, LivingEntity target) {
        org.bukkit.util.Vector to = target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        org.bukkit.util.Vector look = target.getLocation().getDirection().setY(0);
        return to.lengthSquared() > 0.01 && look.lengthSquared() > 0.01 && to.normalize().dot(look.normalize()) > 0.4;
    }

    boolean test(Act a) {
        for (Predicate<Act> t : tests) {
            if (!t.test(a)) {
                return false;
            }
        }
        return true;
    }
}
