package me.tearsmilk.systematic.money;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** The money of StartyFy, also of a build of it under another name: what /balance shows. */
public final class StartyBank implements Bank {

    private static final String API = "me.tearsmilk.startyfy" + ".api.";

    private static Object ask(String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            throw new ClassNotFoundException("StartyFy");
        }
        ClassLoader loader = owner.getClass().getClassLoader();
        Object money = Class.forName(API + "StartyApi", true, loader).getMethod("money").invoke(null);
        return Class.forName(API + "MoneyApi", true, loader).getMethod(method, types).invoke(money, args);
    }

    private static boolean yes(String method, Class<?>[] types, Object... args) {
        try {
            return (Boolean) ask(method, types, args);
        } catch (ReflectiveOperationException | LinkageError e) {
            return false; // not here, or an older one
        }
    }

    @Override
    public String id() {
        return "startyfy";
    }

    @Override
    public boolean available() {
        return yes("available", new Class<?>[0]);
    }

    @Override
    public double balance(UUID player) {
        try {
            return (Double) ask("balance", new Class<?>[] {UUID.class}, player);
        } catch (ReflectiveOperationException | LinkageError e) {
            return Double.NaN;
        }
    }

    @Override
    public boolean take(UUID player, double sum) {
        return yes("take", new Class<?>[] {UUID.class, double.class, String.class}, player, sum, "Systematic");
    }

    @Override
    public boolean give(UUID player, double sum) {
        return yes("give", new Class<?>[] {UUID.class, double.class, String.class}, player, sum, "Systematic");
    }

    @Override
    public boolean whole() {
        return yes("whole", new Class<?>[0]);
    }
}
