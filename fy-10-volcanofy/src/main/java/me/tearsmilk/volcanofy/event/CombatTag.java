package me.tearsmilk.volcanofy.event;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who has fought another player a moment ago: such players may not teleport to the volcano. */
public final class CombatTag implements Listener {

    private final VolcanoFyPlugin plugin;
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();

    public CombatTag(VolcanoFyPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean fighting(Player p) {
        Long at = last.get(p.getUniqueId());
        return at != null && System.currentTimeMillis() - at < plugin.getConfig().getInt("teleport.combat-seconds") * 1000L;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Player by = Attacker.of(event.getDamager());
        if (by != null && event.getEntity() instanceof Player && by != event.getEntity()) {
            long now = System.currentTimeMillis();
            last.put(by.getUniqueId(), now);
            last.put(event.getEntity().getUniqueId(), now);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        last.remove(event.getPlayer().getUniqueId());
    }
}
