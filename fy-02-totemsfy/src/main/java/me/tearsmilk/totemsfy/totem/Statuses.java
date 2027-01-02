package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Timed states after a rescue: invulnerable, thorns, vanished. In memory only. */
public final class Statuses implements Listener {

    private final TotemsFyPlugin plugin;
    private final Map<UUID, Long> invulnerable = new ConcurrentHashMap<>();
    private final Map<UUID, double[]> thorns = new ConcurrentHashMap<>(); // {until, percent}
    private final Map<UUID, Long> vanished = new ConcurrentHashMap<>();

    public Statuses(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void invulnerable(Player player, int ticks) {
        invulnerable.put(player.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
    }

    public void thorns(Player player, int ticks, double percent) {
        thorns.put(player.getUniqueId(), new double[] {System.currentTimeMillis() + ticks * 50D, percent});
    }

    public void vanish(Player player, int ticks) {
        long until = System.currentTimeMillis() + ticks * 50L;
        vanished.put(player.getUniqueId(), until);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            hide(viewer, player);
        }
        plugin.sched().entityLater(player, () -> {
            Long now = vanished.get(player.getUniqueId());
            if (now != null && now == until) { // not prolonged meanwhile
                reveal(player);
            }
        }, ticks);
    }

    private void hide(Player viewer, Player target) {
        if (!viewer.equals(target)) {
            plugin.sched().entity(viewer, () -> viewer.hidePlayer(plugin, target));
        }
    }

    private void reveal(Player player) {
        if (vanished.remove(player.getUniqueId()) == null) {
            return;
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) {
                plugin.sched().entity(viewer, () -> viewer.showPlayer(plugin, player));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        UUID id = event.getEntity().getUniqueId();
        Long until = invulnerable.get(id);
        if (until == null) {
            return;
        }
        if (until < System.currentTimeMillis()) {
            invulnerable.remove(id);
        } else if (event.getCause() != EntityDamageEvent.DamageCause.VOID
                && event.getCause() != EntityDamageEvent.DamageCause.SUICIDE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || plugin.combat().active()) {
            return;
        }
        Player victim = (Player) event.getEntity();
        double[] state = thorns.get(victim.getUniqueId());
        if (state == null) {
            return;
        }
        if (state[0] < System.currentTimeMillis()) {
            thorns.remove(victim.getUniqueId());
            return;
        }
        LivingEntity attacker = attacker(event.getDamager());
        if (attacker != null && !attacker.equals(victim) && plugin.sched().owns(attacker.getLocation())) {
            plugin.combat().hurt(victim, attacker, taken(event) * state[1] / 100D);
        }
    }

    /** Final damage plus what golden hearts soaked up: a rescued player always has some. */
    @SuppressWarnings("deprecation")
    private static double taken(EntityDamageByEntityEvent event) {
        double absorbed = event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)
                ? event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) : 0D;
        return event.getFinalDamage() - absorbed;
    }

    /** The living entity behind a hit, looking through arrows and other projectiles. */
    public static LivingEntity attacker(Entity damager) {
        if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof LivingEntity) {
            return (LivingEntity) ((Projectile) damager).getShooter();
        }
        return damager instanceof LivingEntity ? (LivingEntity) damager : null;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        for (UUID id : vanished.keySet()) {
            Player hidden = Bukkit.getPlayer(id);
            if (hidden != null) {
                hide(event.getPlayer(), hidden);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        reveal(event.getPlayer());
        invulnerable.remove(id);
        thorns.remove(id);
    }
}
