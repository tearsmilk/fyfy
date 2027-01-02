package me.tearsmilk.startyfy.base;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Locale;

/** A place as text: "world;x;y;z;yaw;pitch". The world may be missing for a while. */
public final class Spot {

    private Spot() {}

    public static String write(Location l) {
        return l.getWorld().getName().replace(';', ' ') + String.format(Locale.ROOT, ";%.3f;%.3f;%.3f;%.1f;%.1f", l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    /** null when the text makes no sense or the world is not loaded */
    public static Location read(String text) {
        String[] f = text == null ? new String[0] : text.split(";");
        World w = f.length == 6 ? Bukkit.getWorld(f[0]) : null;
        if (w == null) {
            return null;
        }
        try {
            return new Location(w, Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), Float.parseFloat(f[4]), Float.parseFloat(f[5]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "12 64 -5, world" */
    public static String show(String text) {
        String[] f = text.split(";");
        try {
            return f.length < 4 ? text : Math.round(Double.parseDouble(f[1])) + " " + Math.round(Double.parseDouble(f[2])) + " "
                    + Math.round(Double.parseDouble(f[3])) + ", " + f[0];
        } catch (NumberFormatException e) {
            return text;
        }
    }
}
