package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Players who cannot walk for a moment. Ends by time, by death, and as soon as the player is out of the rain. */
final class Freeze implements Listener {

    private static final int PERIOD = 5;
    /** Below 140 the frost is only seen and does not hurt. */
    private static final int FROST = 130;

    private static Method setFreezeTicks;

    static {
        try {
            setFreezeTicks = Entity.class.getMethod("setFreezeTicks", int.class);
        } catch (NoSuchMethodException ignored) {
            // before 1.17 there is no frost on the screen
        }
    }

    private static final class Hold {
        final ActiveRain rain;
        Location at;
        int left;

        Hold(ActiveRain rain, Location at) {
            this.rain = rain;
            this.at = at;
        }
    }

    private final RainFyPlugin plugin;
    private final Map<UUID, Hold> held = new ConcurrentHashMap<>();

    Freeze(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    boolean frozen(Player p) {
        return held.containsKey(p.getUniqueId());
    }

    /** Player's thread. A second hit makes it longer, not double. */
    void freeze(Player p, ActiveRain rain, int ticks) {
        if (p.isDead() || ticks <= 0 || plugin.tracker().rainOf(p) != rain) {
            return;
        }
        Hold h = held.get(p.getUniqueId());
        if (h != null) {
            h.left = Math.max(h.left, ticks);
            return;
        }
        h = new Hold(rain, p.getLocation());
        h.left = ticks;
        held.put(p.getUniqueId(), h);
        p.leaveVehicle();
        keep(p, h);
    }

    private void keep(Player p, Hold h) {
        if (held.get(p.getUniqueId()) != h) {
            return;
        }
        if (h.left <= 0 || !p.isOnline() || p.isDead() || h.rain.ended() || plugin.tracker().rainOf(p) != h.rain) {
            held.remove(p.getUniqueId(), h);
            frost(p, 0);
            return;
        }
        // The client must know it too, otherwise the player jerks back and forth. Ends by itself right after.
        p.addPotionEffect(new PotionEffect(Compat.effect("slowness"), PERIOD * 2, 6, false, false, false));
        frost(p, FROST);
        h.left -= PERIOD;
        plugin.sched().entityLater(p, () -> keep(p, h), PERIOD);
    }

    private static void frost(Player p, int ticks) {
        if (setFreezeTicks != null) {
            try {
                setFreezeTicks.invoke(p, ticks);
            } catch (ReflectiveOperationException ignored) {
                // only a look
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Hold h = held.isEmpty() ? null : held.get(e.getPlayer().getUniqueId());
        Location to = e.getTo();
        if (h == null || to == null) {
            return;
        }
        double x = to.getX() - h.at.getX();
        double z = to.getZ() - h.at.getZ();
        double off = x * x + z * z;
        if (h.at.getWorld() != to.getWorld() || off > 9) {
            h.at = to.clone(); // teleported by somebody
        } else if (off > 0.09) { // falling and looking around are allowed
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        held.remove(e.getPlayer().getUniqueId());
    }
}
