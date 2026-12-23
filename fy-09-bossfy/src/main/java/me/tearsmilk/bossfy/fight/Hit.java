package me.tearsmilk.bossfy.fight;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** One hit of a player on the boss, on its way through the filters. */
public final class Hit {

    public final Player player;
    /** What touched the boss: the player, an arrow, a wolf... */
    public final Entity source;
    public final boolean melee;
    /** Damage after armour; filters may change it. 0 = nothing happens. */
    public double damage;

    public Hit(Player player, Entity source, double damage) {
        this.player = player;
        this.source = source;
        this.melee = source == player;
        this.damage = damage;
    }

    /** Changes hits before they are counted: shields, mirrors, weak spots. */
    public interface Filter {
        void apply(Hit hit);
    }
}
