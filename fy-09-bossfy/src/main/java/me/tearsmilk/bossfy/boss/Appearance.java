package me.tearsmilk.bossfy.boss;

import org.bukkit.entity.LivingEntity;

/**
 * One extra part of the look (particles, orbiting blocks, armour stands...), "looks:" of a boss.
 * Everything runs on the thread of the arena. One object lives for one body.
 */
public interface Appearance {

    /** The entity has just appeared (again, if another plugin removed it). Tag own entities with {@code body.own(entity)}. */
    void attach(BossBody body, LivingEntity entity);

    /** Every tick. */
    void tick(BossBody body, LivingEntity entity, long tick);

    /** Remove everything that was spawned. Must be safe to call twice. */
    void remove();

    /** Made once per boss type while bosses.yml is read; {@link #create} is called for every fight. */
    interface Factory {
        Appearance create();
    }
}
