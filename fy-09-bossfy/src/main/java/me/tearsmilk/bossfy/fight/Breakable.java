package me.tearsmilk.bossfy.fight;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/** An entity of an ability that players can break. Its health is counted by the plugin. */
public final class Breakable {

    public final Entity entity;
    public final double max;
    private double health;
    private long lastTick = -100;
    private double lastDamage;
    private final Consumer<Player> onBroken;

    Breakable(Entity entity, double health, Consumer<Player> onBroken) {
        this.entity = entity;
        this.max = health;
        this.health = health;
        this.onBroken = onBroken;
    }

    public double health() {
        return health;
    }

    /** Still there: neither broken nor removed. */
    public boolean alive() {
        return health > 0 && entity.isValid();
    }

    /** Like any mob it can be hurt twice a second; a stronger hit in between counts by the difference. */
    void hit(Player player, double damage, long tick) {
        double real = tick - lastTick < 10 ? damage - lastDamage : damage;
        if (health <= 0 || real <= 0) {
            return;
        }
        if (tick - lastTick >= 10) {
            lastTick = tick;
        }
        lastDamage = damage;
        health -= real;
        if (health <= 0) {
            remove();
            if (onBroken != null) {
                onBroken.accept(player);
            }
        }
    }

    public void remove() {
        health = Math.min(health, 0);
        entity.remove();
    }
}
