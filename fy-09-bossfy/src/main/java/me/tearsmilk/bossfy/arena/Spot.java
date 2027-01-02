package me.tearsmilk.bossfy.arena;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.Locale;

/** A point with a direction, without a world: arenas may load before their world. */
public final class Spot {

    public final double x;
    public final double y;
    public final double z;
    public final float yaw;
    public final float pitch;

    public Spot(double x, double y, double z, float yaw, float pitch) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public static Spot of(Location l) {
        return new Spot(l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    public Location in(World world) {
        return new Location(world, x, y, z, yaw, pitch);
    }

    /** @throws IllegalArgumentException for anything but "x y z [yaw pitch]" */
    public static Spot parse(String text) {
        String[] p = text == null ? new String[0] : text.trim().split("\\s+");
        if (p.length != 3 && p.length != 5) {
            throw new IllegalArgumentException("expected 'x y z yaw pitch', found '" + text + "'");
        }
        double[] n = new double[5];
        for (int i = 0; i < p.length; i++) {
            n[i] = Double.parseDouble(p[i]);
        }
        return new Spot(n[0], n[1], n[2], (float) n[3], (float) n[4]);
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%.2f %.2f %.2f %.1f %.1f", x, y, z, yaw, pitch);
    }
}
