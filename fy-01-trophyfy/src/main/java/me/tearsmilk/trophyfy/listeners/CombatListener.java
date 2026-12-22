package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.hunt.HuntManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

/** Transfers / pays out a trophy when a bearer is killed by another player. */
public final class CombatListener implements Listener {

    private final HuntManager hunt;

    public CombatListener(HuntManager hunt) {
        this.hunt = hunt;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (!hunt.isRunning() || !hunt.isBearer(victim.getUniqueId())) {
            return;
        }
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            // died with no player killer (fall, mob, etc.) -> trophy drops and re-rolls
            hunt.removeBearer(victim.getUniqueId(), true);
            return;
        }
        hunt.handleKill(victim.getUniqueId(), killer);
    }
}
