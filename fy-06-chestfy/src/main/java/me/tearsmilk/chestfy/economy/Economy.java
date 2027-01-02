package me.tearsmilk.chestfy.economy;

import org.bukkit.OfflinePlayer;

/** A place money is taken from. Third-party ones are reached by reflection. */
public interface Economy {

    String id();

    boolean available();

    double balance(OfflinePlayer player);

    /**
     * Take the amount. Must return false and change nothing when it cannot be paid.
     *
     * @throws UnknownPaymentException when the other plugin broke after it had been asked for the money
     */
    boolean withdraw(OfflinePlayer player, double amount);

    /** Never throws; false when it did not work or nobody can tell. */
    boolean deposit(OfflinePlayer player, double amount);

    /** True when the currency has no fractions (PlayerPoints). */
    default boolean whole() {
        return false;
    }
}
