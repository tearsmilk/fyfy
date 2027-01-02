package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

/** Who hurts whom: players and the boss, guards, things of abilities, players among themselves. */
public final class DamageListener implements Listener {

    private final BossFyPlugin plugin;

    public DamageListener(BossFyPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean override(String what) {
        return plugin.getConfig().getBoolean("protection.override-other-plugins." + what);
    }

    private static Entity damager(EntityDamageEvent event) {
        return event instanceof EntityDamageByEntityEvent ? ((EntityDamageByEntityEvent) event).getDamager() : null;
    }

    /** The mob behind a hit: itself or who shot. */
    private static Entity mob(Entity damager) {
        if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Entity) {
            return (Entity) ((Projectile) damager).getShooter();
        }
        return damager;
    }

    /** Early, so that other plugins do not react to hits that never count. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onEarly(EntityDamageEvent event) {
        Entity victim = event.getEntity();
        Entity by = damager(event);
        Entities.Role role = plugin.entities().role(victim);
        if (role != null) {
            if (role == Entities.Role.PART) {
                event.setCancelled(true);
            } else if (role != Entities.Role.GUARD && Attacker.of(by) == null) {
                event.setCancelled(true); // fall, fire, drowning, walls, other mobs, /kill
            } else if (role == Entities.Role.GUARD && by != null && plugin.entities().fight(mob(by)) != null) {
                event.setCancelled(true); // one of their own
            }
            return;
        }
        if (by == null) {
            return;
        }
        Entity mob = mob(by);
        Entities.Role from = plugin.entities().role(mob);
        if (from != null) {
            Fight f = plugin.fights().of(mob);
            if (f == null || from == Entities.Role.PART || from == Entities.Role.OBJECT) {
                event.setCancelled(true);
            } else if (from == Entities.Role.BOSS) {
                if (f.ownDamage() >= 0) {
                    event.setDamage(f.ownDamage()); // the difficulty of the world does not change it
                } else if (!f.type.vanillaAttacks || !f.active()) {
                    event.setCancelled(true);
                }
            } else if (victim instanceof Player && f.guardDamage(mob) != null) {
                event.setDamage(f.guardDamage(mob));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent event) {
        Boolean pvp = pvp(event);
        if (pvp != null && !pvp) {
            event.setCancelled(true);
        }
    }

    /** Null when this is not a hit between two players with an arena involved. */
    private Boolean pvp(EntityDamageByEntityEvent event) {
        Player by = event.getEntity() instanceof Player ? Attacker.of(event.getDamager()) : null;
        if (by == null || by == event.getEntity()) {
            return null;
        }
        Arena a = plugin.arenas().at(event.getEntity().getLocation());
        a = a == null ? plugin.arenas().at(by.getLocation()) : a;
        return a == null ? null : a.pvp() != null ? a.pvp() : plugin.getConfig().getBoolean("arena.pvp");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHit(EntityDamageByEntityEvent event) {
        Entity victim = event.getEntity();
        Entities.Role role = plugin.entities().role(victim);
        if (role == Entities.Role.BOSS || role == Entities.Role.OBJECT) {
            Player p = Attacker.of(event.getDamager());
            if (p == null || event.isCancelled() && !override("boss-hits")) {
                event.setCancelled(true);
                return;
            }
            Fight f = plugin.fights().of(victim);
            if (f == null || !f.active()) {
                event.setCancelled(true);
            } else if (role == Entities.Role.OBJECT) {
                event.setCancelled(true); // its health is counted by the plugin
                Breakable b = f.breakable(victim);
                if (b != null && f.canTarget(p)) {
                    b.hit(p, event.getFinalDamage(), f.tick());
                }
            } else if (victim != f.body().entity() && !victim.equals(f.body().entity())) {
                event.setCancelled(true);
            } else {
                double shown = event.getFinalDamage();
                boolean counted = f.takeHit(p, event.getDamager(), shown) > 0;
                event.setCancelled(!counted);
                if (counted) {
                    f.body().brace();
                    if (shown >= f.body().braceLimit()) {
                        event.setDamage(f.body().braceLimit() * 0.4);
                    }
                }
            }
            return;
        }
        if (!event.isCancelled() || !(victim instanceof Player)) {
            return;
        }
        Entity mob = mob(event.getDamager());
        Fight f = plugin.fights().of(mob);
        if (f != null && plugin.entities().role(mob) == Entities.Role.BOSS && f.ownDamage() >= 0 && override("player-damage")) {
            event.setCancelled(false);
        } else if (Boolean.TRUE.equals(pvp(event)) && override("pvp")) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDone(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player && plugin.entities().role(event.getDamager()) == Entities.Role.BOSS) {
            Fight f = plugin.fights().of(event.getDamager());
            if (f != null && f.ownDamage() >= 0) {
                f.ownAccepted();
            }
        }
    }
}
