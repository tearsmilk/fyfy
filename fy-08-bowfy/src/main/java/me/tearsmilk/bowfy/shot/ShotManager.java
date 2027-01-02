package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Everything that is in the air right now, and who it belongs to. */
public final class ShotManager implements Listener {

    /** Something that lives for several ticks: a projectile, an area, a web. */
    interface Live {
        Player owner();

        /** Undo everything at once, without a scheduler. */
        void dispose();
    }

    private final BowFyPlugin plugin;
    private final Set<Live> live = ConcurrentHashMap.newKeySet();
    private final Set<UUID> carriers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> tickets = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();

    public ShotManager(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** The pass every shot of this player's current life carries. */
    long ticket(Player player) {
        return tickets.computeIfAbsent(player.getUniqueId(), k -> counter.incrementAndGet());
    }

    boolean valid(Player player, long ticket) {
        Long now = tickets.get(player.getUniqueId());
        return now != null && now == ticket && player.isOnline();
    }

    /** Everything this player has in the air ends on its next tick. */
    public void stop(Player player) {
        tickets.remove(player.getUniqueId());
    }

    public void stopAll() {
        tickets.clear();
    }

    boolean add(Live l) {
        int max = plugin.getConfig().getInt("limits.active-per-player", 80);
        int mine = 0;
        for (Live other : live) {
            if (other.owner().equals(l.owner())) {
                mine++;
            }
        }
        return mine < max && live.size() < plugin.getConfig().getInt("limits.active-total", 600) && live.add(l);
    }

    void remove(Live l) {
        live.remove(l);
    }

    Set<UUID> carriers() {
        return carriers;
    }

    /** Projectiles, areas and webs that still exist. */
    public int active() {
        return live.size();
    }

    /** The plugin is being disabled. */
    public void disposeAll() {
        tickets.clear();
        for (Live l : new ArrayList<>(live)) {
            l.dispose();
        }
        live.clear();
        carriers.clear();
        if (!plugin.sched().isFolia()) {
            for (World w : plugin.getServer().getWorlds()) {
                for (Entity e : w.getEntities()) {
                    if (e.getScoreboardTags().contains(Carrier.TAG)) {
                        e.remove();
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        stop(event.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        stop(event.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        stop(event.getPlayer());
    }

    /** The flying picture must never do anything by itself. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCarrierDamage(EntityDamageByEntityEvent event) {
        if (carriers.contains(event.getDamager().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCarrierHit(ProjectileHitEvent event) {
        if (carriers.contains(event.getEntity().getUniqueId()) && (Event) event instanceof Cancellable) { // cancellable since 1.17
            ((Cancellable) (Event) event).setCancelled(true);
        }
    }
}
