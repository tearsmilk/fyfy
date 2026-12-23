package me.tearsmilk.volcanofy.event;

import org.bukkit.Bukkit;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EvokerFangs;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;

/** The player behind a hit. */
public final class Attacker {

    private Attacker() {}

    /** The owner of an arrow, a pet, a cloud, lit TNT; null when no player online is behind it. */
    public static Player of(Entity e) {
        for (int i = 0; i < 4 && e != null; i++) { // an arrow of a tamed mob of a player...
            Object next;
            if (e instanceof Player) {
                return (Player) e;
            } else if (e instanceof Projectile) {
                next = ((Projectile) e).getShooter();
            } else if (e instanceof AreaEffectCloud) {
                next = ((AreaEffectCloud) e).getSource();
            } else if (e instanceof TNTPrimed) {
                next = ((TNTPrimed) e).getSource();
            } else if (e instanceof EvokerFangs) {
                next = ((EvokerFangs) e).getOwner();
            } else if (e instanceof Tameable) {
                AnimalTamer t = ((Tameable) e).getOwner();
                next = t == null ? null : Bukkit.getPlayer(t.getUniqueId());
            } else {
                next = null;
            }
            e = next instanceof Entity ? (Entity) next : null;
        }
        return null;
    }
}
