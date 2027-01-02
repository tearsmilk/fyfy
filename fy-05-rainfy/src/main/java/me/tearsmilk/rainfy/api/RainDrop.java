package me.tearsmilk.rainfy.api;

import org.bukkit.entity.Entity;

import java.util.UUID;

/** One falling thing. */
public interface RainDrop {

    /** Id from drops.types of the rain file. */
    String type();

    /** Null for drops made of particles only. */
    Entity entity();

    double value();

    void setValue(double value);

    /** The player it was spawned for. */
    UUID owner();

    void remove();
}
