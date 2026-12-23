package me.tearsmilk.skillsfy.perk;

import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerFishEvent;

import java.util.List;

/**
 * One building block of a perk. Made once from the file and shared by all players, so it keeps nothing about them;
 * the level comes with the {@link Live}. Every method is called on the thread of the player.
 */
public abstract class Effect {

    /** Where it wants to be called. */
    public enum Hook { BREAK, EXP, DROPS, WEAR, STRIKE, HIT, HURT, WOUND, DEATH, KILL, SHOOT, FISH, TICK, USE, OTHER }

    private Params params;
    private When when = When.ALWAYS;
    private Hook[] hooks;

    final Effect init(Params p, When w, Hook... at) {
        params = p;
        when = w;
        hooks = at;
        return this;
    }

    final Params params() {
        return params;
    }

    final Hook[] hooks() {
        return hooks;
    }

    final boolean fits(Act a) {
        return when.test(a);
    }

    /** A block of the game is broken for good, its drops are not there yet. {@code out} = what comes in addition. */
    void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {}

    /** Percent of vanilla experience in addition. @param from block, mob or fish */
    double exp(Live l, Act a, String from) {
        return 0;
    }

    /** Percent of the damage of a hit in addition. */
    double strike(Live l, Act a) {
        return 0;
    }

    /** The hit has landed. */
    void hit(Live l, Act a, double damage) {}

    /** Percent of the damage that does not come through, 1000 = avoided completely. */
    double hurt(Live l, Act a) {
        return 0;
    }

    /** The player was wounded by the target. */
    void wound(Live l, Act a, double damage) {}

    /** The player would die now. @return whether he lives */
    boolean death(Live l, Act a) {
        return false;
    }

    /** @param farmed the mob comes from a spawner or a farm: no additional items */
    void kill(Live l, Act a, EntityDeathEvent e, boolean farmed) {}

    void shoot(Live l, Act a, EntityShootBowEvent e) {}

    void fish(Live l, Act a, PlayerFishEvent e) {}

    /** Once a second. */
    void tick(Live l, Act a, State s) {}

    /** The gesture was made and paid. */
    void use(Live l, Act a) {}

    /** What a player has: an effect of a perk with the level of that perk. */
    static final class Live {
        final Perk perk;
        final Effect effect;
        final int level;
        final PerkModule module;

        Live(Perk perk, Effect effect, int level, PerkModule module) {
            this.perk = perk;
            this.effect = effect;
            this.level = level;
            this.module = module;
        }

        double v(me.tearsmilk.skillsfy.logic.Scale s) {
            return s.at(level, perk.node.max);
        }

        boolean on(Player p, Act a) {
            return (perk.active == null || module.state(p).pool.left(perk.id(), System.currentTimeMillis()) > 0) && effect.fits(a);
        }
    }

    /** Collects what a broken block gives in addition. */
    static final class Breaking {
        /** Not laid by a player, or a ripe plant. */
        boolean natural;
        boolean drops;
        final List<org.bukkit.inventory.ItemStack> extra = new java.util.ArrayList<>();
    }
}
