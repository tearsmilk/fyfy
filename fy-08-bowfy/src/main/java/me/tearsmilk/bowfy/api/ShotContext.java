package me.tearsmilk.bowfy.api;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * What a building block knows about the moment it runs in. Everything here belongs to
 * the current thread, on Folia as well: use it at once and do not keep it for later.
 */
public interface ShotContext {

    Player shooter();

    /** Id of the mode the player fired, also inside sub-projectiles. */
    String mode();

    /** A copy of the place where it happens. */
    Location location();

    /** Flight direction, length 1. */
    Vector direction();

    /** The entity that was hit, or null. */
    LivingEntity target();

    /** The block that was hit, or null. */
    Block block();

    /** Damage multiplier: draw, bow, upgrades. */
    double power();

    /** Damage taken by the target of this hit after armour, 0 when there was none. */
    double dealt();

    /**
     * Damage through a normal damage event with the shooter as the damager.
     *
     * @return false when the hit was forbidden or absorbed; do nothing else to the target then
     */
    boolean hurt(LivingEntity target, double damage);

    /** Those the shooter may attack, nearest first. */
    List<LivingEntity> enemies(double radius);

    /** Other players that count as friends, and the shooter's pets, nearest first. */
    List<LivingEntity> allies(double radius);
}
