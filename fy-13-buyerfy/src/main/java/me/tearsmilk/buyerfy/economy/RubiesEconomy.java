package me.tearsmilk.buyerfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** The second currency of StartyFy. Only when it is asked for by name, "auto" never means it. */
public final class RubiesEconomy implements Economy {

    private static final String API = "me.tearsmilk.startyfy.api.";

    @Override
    public String id() {
        return "rubies";
    }

    private static Object ask(String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy"); // a build under another name answers to this one too
        if (owner == null || !owner.isEnabled()) {
            throw new ClassNotFoundException("StartyFy");
        }
        ClassLoader loader = owner.getClass().getClassLoader();
        Object rubies = Class.forName(API + "StartyApi", true, loader).getMethod("rubies").invoke(null);
        return Class.forName(API + "RubiesApi", true, loader).getMethod(method, types).invoke(rubies, args);
    }

    @Override
    public boolean available() {
        try {
            return (Boolean) ask("available", new Class<?>[0]);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    @Override
    public double balance(OfflinePlayer player) {
        try {
            return available() ? (Long) ask("get", new Class<?>[] {UUID.class}, player.getUniqueId()) : Double.NaN;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return Double.NaN; // unknown is not the same as nothing
        }
    }

    private static boolean change(String method, OfflinePlayer player, long amount) {
        try {
            return (Boolean) ask(method, new Class<?>[] {UUID.class, long.class, String.class}, player.getUniqueId(), amount, "BuyerFy");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        return change("take", player, (long) Math.ceil(amount));
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        return change("give", player, (long) Math.floor(amount));
    }

    @Override
    public boolean whole() {
        return true;
    }
}
