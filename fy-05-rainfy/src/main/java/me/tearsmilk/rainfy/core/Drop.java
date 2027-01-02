package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.api.RainDrop;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** One falling thing. Its fields belong to the thread that owns the entity (or the place, for particles). */
public final class Drop implements RainDrop {

    final DropEngine engine;
    final ActiveRain rain;
    final DropType type;
    final UUID owner;
    /** Null for particles. */
    final Entity entity;
    final AtomicBoolean gone = new AtomicBoolean();

    volatile double value;
    /** Last known place. */
    volatile Location at;
    /** For particles: where it hits the ground. */
    double ground;
    int age;
    boolean landed;

    Drop(DropEngine engine, ActiveRain rain, DropType type, UUID owner, Entity entity, Location at, double value) {
        this.engine = engine;
        this.rain = rain;
        this.type = type;
        this.owner = owner;
        this.entity = entity;
        this.at = at;
        this.value = value;
    }

    @Override
    public String type() {
        return type.id;
    }

    @Override
    public Entity entity() {
        return entity;
    }

    @Override
    public double value() {
        return value;
    }

    @Override
    public void setValue(double value) {
        this.value = value;
    }

    @Override
    public UUID owner() {
        return owner;
    }

    /** Any thread. */
    @Override
    public void remove() {
        if (engine.forget(this) && entity != null) {
            engine.discard(entity);
        }
    }

    /** Without the scheduler, for a stopping plugin. */
    void removeNow() {
        if (engine.forget(this) && entity != null) {
            entity.remove();
        }
    }
}
