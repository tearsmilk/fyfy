package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/** What a player has selected with WorldEdit, when that is installed instead of our axe. */
final class ForeignSelection {

    private ForeignSelection() {}

    static Box of(Player p) {
        Plugin we = Bukkit.getPluginManager().getPlugin("WorldEdit");
        if (we == null) {
            we = Bukkit.getPluginManager().getPlugin("FastAsyncWorldEdit");
        }
        if (we == null || !we.isEnabled()) {
            return null;
        }
        try {
            Object session = we.getClass().getMethod("getSession", Player.class).invoke(we, p);
            Object world = session.getClass().getMethod("getSelectionWorld").invoke(session);
            if (world == null || !p.getWorld().getName().equals(world.getClass().getMethod("getName").invoke(world))) {
                return null;
            }
            Method selection = null;
            for (Method m : session.getClass().getMethods()) {
                if (m.getName().equals("getSelection") && m.getParameterCount() == 1) {
                    selection = m;
                }
            }
            if (selection == null) {
                return null;
            }
            Object region = selection.invoke(session, world); // throws when it is not complete
            Class<?> type = Class.forName("com.sk89q.worldedit.regions.Region", true, we.getClass().getClassLoader());
            int[] a = point(type.getMethod("getMinimumPoint").invoke(region));
            int[] b = point(type.getMethod("getMaximumPoint").invoke(region));
            return new Box(a[0], a[1], a[2], b[0], b[1], b[2]);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    private static int[] point(Object v) throws ReflectiveOperationException {
        int[] out = new int[3];
        for (int i = 0; i < 3; i++) {
            String axis = "xyz".substring(i, i + 1);
            Method m;
            try {
                m = v.getClass().getMethod(axis);
            } catch (NoSuchMethodException e) {
                m = v.getClass().getMethod("getBlock" + axis.toUpperCase(java.util.Locale.ROOT));
            }
            out[i] = ((Number) m.invoke(v)).intValue();
        }
        return out;
    }
}
