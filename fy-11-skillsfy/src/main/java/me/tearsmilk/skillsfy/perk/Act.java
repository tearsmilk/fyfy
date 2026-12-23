package me.tearsmilk.skillsfy.perk;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.concurrent.ThreadLocalRandom;

/** What is happening now: the player, his tool and, when there is one, the block, the enemy and the kind of damage. */
public final class Act {

    public final Player player;
    public ItemStack tool;
    public Block block;
    /** Kept apart from the block, which may be gone already. */
    public Material material;
    public LivingEntity target;
    /** An arrow did it. */
    public boolean shot;
    /** Name of the EntityDamageEvent.DamageCause. */
    public String cause;
    /** Weaker between players: perks.pvp of the config. */
    public double factor = 1;

    public Act(Player player) {
        this.player = player;
        this.tool = player.getInventory().getItemInMainHand();
    }

    public Act block(Block b, Material m) {
        block = b;
        material = m;
        return this;
    }

    public Act target(LivingEntity e, double pvp) {
        target = e;
        factor = e instanceof Player ? pvp : 1;
        return this;
    }

    public boolean roll(double percent) {
        return ThreadLocalRandom.current().nextDouble() * 100 < percent * factor;
    }
}
