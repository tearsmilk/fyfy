package me.tearsmilk.buyerfy.economy;

import org.bukkit.OfflinePlayer;

/** A place money is taken from. Third-party ones are reached by reflection. */
public interface Economy {

    String id();

    boolean available();

    /** NaN when it cannot be asked. */
    double balance(OfflinePlayer player);

    /** Take the amount. Must return false and change nothing when it cannot be paid. */
    boolean withdraw(OfflinePlayer player, double amount);

    boolean deposit(OfflinePlayer player, double amount);

    /** True when the currency has no fractions (PlayerPoints). */
    default boolean whole() {
        return false;
    }
}
