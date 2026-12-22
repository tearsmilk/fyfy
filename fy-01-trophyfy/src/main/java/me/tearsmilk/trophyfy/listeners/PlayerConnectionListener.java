package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.hunt.HuntManager;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Auto-starts hunts when enough players are online; handles bearer logout. */
public final class PlayerConnectionListener implements Listener {

    private final HuntManager hunt;
    private final SchedulerAdapter scheduler;

    public PlayerConnectionListener(HuntManager hunt, SchedulerAdapter scheduler) {
        this.hunt = hunt;
        this.scheduler = scheduler;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Defer a second so the player is fully in the world before we touch them.
        scheduler.runGlobalLater(() -> {
            hunt.reapplyVisualsIfBearer(player);
            hunt.tryAutoStart();
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        hunt.handleBearerQuit(player.getUniqueId(), player.getName());
    }
}
