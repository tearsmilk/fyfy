package me.tearsmilk.systematic.money;

import java.util.UUID;

/** A place where the money of the players lies. Other plugins are reached by reflection. Main thread. */
public interface Bank {

    String id();

    boolean available();

    /** NaN when it cannot be asked. */
    double balance(UUID player);

    /** All or nothing. */
    boolean take(UUID player, double sum);

    boolean give(UUID player, double sum);

    /** There are no fractions. */
    boolean whole();
}
