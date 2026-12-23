package me.tearsmilk.bowfy.api;

import me.tearsmilk.bowfy.util.Params;
import org.bukkit.util.Vector;

/** Changes the way a projectile flies: projectile.flight in modes.yml. */
public interface FlightModifier {

    /**
     * Called every tick before the projectile moves.
     *
     * @param velocity blocks per tick; may be changed and returned
     * @param age      ticks since the shot
     * @param settings the "projectile" section of the mode
     */
    Vector apply(ShotContext context, Vector velocity, int age, Params settings);
}
