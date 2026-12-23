package me.tearsmilk.bowfy.api.event;

import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/** A projectile touched an entity or a block. When cancelled, an entity is flown through and a block just ends the flight. */
public final class BowHitEvent extends BowEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final LivingEntity entity;
    private final Block block;
    private double damage;

    public BowHitEvent(Player player, String mode, LivingEntity entity, Block block, double damage) {
        super(player, mode);
        this.entity = entity;
        this.block = block;
        this.damage = damage;
    }

    /** May be null. */
    public LivingEntity getEntity() {
        return entity;
    }

    /** May be null. */
    public Block getBlock() {
        return block;
    }

    /** Direct damage of the projectile before armour; actions deal their own damage separately. */
    public double getDamage() {
        return damage;
    }

    public void setDamage(double damage) {
        this.damage = Math.max(0D, damage);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
