package me.tearsmilk.bossfy.ability;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * A flat shape on the floor. The same object is drawn as a warning and asked who is hit, so
 * players are hit exactly where they saw the mark. Immutable.
 */
public final class Area {

    private enum Kind { RING, LINE, CONE }

    private final Kind kind;
    public final Location center;
    private final double inner;
    private final double outer;
    private final Vector dir;
    private final double half;
    private final double below;
    private final double above;

    private Area(Kind kind, Location center, double inner, double outer, Vector dir, double half, double below, double above) {
        this.kind = kind;
        this.center = center.clone();
        this.inner = inner;
        this.outer = outer;
        this.dir = dir;
        this.half = half;
        this.below = below;
        this.above = above;
    }

    public static Area circle(Location center, double radius) {
        return ring(center, 0, radius);
    }

    /** Between two circles: the middle is safe. */
    public static Area ring(Location center, double inner, double outer) {
        return new Area(Kind.RING, center, inner, outer, null, 0, 2, 3);
    }

    /** A strip from a point in a horizontal direction. */
    public static Area line(Location from, Vector direction, double length, double width) {
        return new Area(Kind.LINE, from, 0, length, flat(direction), width / 2, 2, 3);
    }

    /** @param degrees the full angle of the cone */
    public static Area cone(Location from, Vector direction, double length, double degrees) {
        return new Area(Kind.CONE, from, 0, length, flat(direction), Math.toRadians(degrees / 2), 2, 3);
    }

    /** Only feet between center - below and center + above are hit. A low roof lets players jump over it. */
    public Area height(double below, double above) {
        return new Area(kind, center, inner, outer, dir, half, below, above);
    }

    private static Vector flat(Vector v) {
        Vector f = new Vector(v.getX(), 0, v.getZ());
        return f.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : f.normalize();
    }

    /** @param feet where the player stands */
    public boolean contains(Location feet) {
        double dy = feet.getY() - center.getY();
        if (dy < -below || dy > above) {
            return false;
        }
        double x = feet.getX() - center.getX();
        double z = feet.getZ() - center.getZ();
        double d = Math.sqrt(x * x + z * z);
        switch (kind) {
            case RING:
                return d >= inner && d <= outer;
            case LINE: {
                double along = x * dir.getX() + z * dir.getZ();
                return along >= 0 && along <= outer && Math.abs(x * dir.getZ() - z * dir.getX()) <= half;
            }
            default:
                return d <= outer && (d < 0.5 || Math.acos(Math.max(-1, Math.min(1, (x * dir.getX() + z * dir.getZ()) / d))) <= half);
        }
    }

    /** Points of the border, about this far from each other. */
    public List<Location> outline(double step) {
        List<Location> out = new ArrayList<>();
        if (kind == Kind.RING) {
            circle(out, outer, 0, Math.PI * 2, step);
            if (inner > 0.5) {
                circle(out, inner, 0, Math.PI * 2, step);
            }
            return out;
        }
        if (kind == Kind.LINE) {
            Vector side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(half);
            for (double d = 0; d <= outer; d += step) {
                out.add(center.clone().add(dir.clone().multiply(d)).add(side));
                out.add(center.clone().add(dir.clone().multiply(d)).subtract(side));
            }
            for (double s = -1; s <= 1; s += step / Math.max(step, half)) {
                out.add(center.clone().add(dir.clone().multiply(outer)).add(side.clone().multiply(s)));
            }
            return out;
        }
        double a = Math.atan2(dir.getZ(), dir.getX());
        circle(out, outer, a - half, a + half, step);
        for (double d = 0; d <= outer; d += step) {
            out.add(center.clone().add(Math.cos(a - half) * d, 0, Math.sin(a - half) * d));
            out.add(center.clone().add(Math.cos(a + half) * d, 0, Math.sin(a + half) * d));
        }
        return out;
    }

    private void circle(List<Location> out, double r, double from, double to, double step) {
        int n = Math.max(6, Math.min(160, (int) Math.ceil(r * (to - from) / step)));
        for (int i = 0; i <= n; i++) {
            double a = from + (to - from) * i / n;
            out.add(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
        }
    }

    /** Points spread evenly inside. */
    public List<Location> fill(double step) {
        List<Location> out = new ArrayList<>();
        for (double x = -outer; x <= outer; x += step) {
            for (double z = -outer; z <= outer; z += step) {
                Location l = center.clone().add(x, 0, z);
                if (contains(l)) {
                    out.add(l);
                }
            }
        }
        return out;
    }
}
