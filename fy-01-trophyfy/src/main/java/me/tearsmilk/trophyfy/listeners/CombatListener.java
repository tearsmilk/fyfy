package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.TrophyFyPlugin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Locale;

/** Combat tagging (anti-relog) and virtual-mode trophy transfer on death. */
public final class CombatListener implements Listener {

    private final TrophyFyPlugin plugin;

    public CombatListener(TrophyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!plugin.combat().enabled()) {
            return;
        }
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player victim = (Player) event.getEntity();
        Player attacker = resolveAttacker(event);
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        tag(victim);
        tag(attacker);
    }

    private Player resolveAttacker(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player) {
            return (Player) event.getDamager();
        }
        if (event.getDamager() instanceof Projectile) {
            ProjectileSource shooter = ((Projectile) event.getDamager()).getShooter();
            if (shooter instanceof Player) {
                return (Player) shooter;
            }
        }
        return null;
    }

    private void tag(Player player) {
        boolean wasTagged = plugin.combat().isTagged(player.getUniqueId());
        plugin.combat().tag(player.getUniqueId());
        if (!wasTagged) {
            plugin.messages().send(player, "combat.tagged",
                    "time", String.valueOf(plugin.config().combatTagSeconds));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.combat().enabled()) {
            return;
        }
        Player player = event.getPlayer();
        if (!plugin.combat().isTagged(player.getUniqueId())) {
            return;
        }
        String message = event.getMessage();
        if (message.length() < 2) {
            return;
        }
        String root = message.substring(1).split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (plugin.combat().isBlockedCommand(root)) {
            event.setCancelled(true);
            plugin.messages().send(player, "combat.command-blocked");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        plugin.combat().clear(victim.getUniqueId());

        if (!plugin.hunt().isRunning() || !plugin.hunt().isBearer(victim.getUniqueId())) {
            return;
        }
        if (plugin.hunt().itemMode()) {
            return; // item mode: TrophyItemListener drops the physical trophy
        }
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            plugin.hunt().removeBearer(victim.getUniqueId(), true); // non-player death
            return;
        }
        plugin.hunt().handleKill(victim.getUniqueId(), killer);
    }
}
