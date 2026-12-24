package me.tearsmilk.trophyfy.listeners;

import me.tearsmilk.trophyfy.TrophyFyPlugin;
import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

/** Auto-start, visual restore, and the anti-relog punishment on logout. */
public final class PlayerConnectionListener implements Listener {

    private final TrophyFyPlugin plugin;
    private final SchedulerAdapter scheduler;

    public PlayerConnectionListener(TrophyFyPlugin plugin, SchedulerAdapter scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        scheduler.runGlobalLater(() -> {
            scheduler.runAtEntity(player, () -> {
                plugin.hunt().cleanUp(player);
                if (plugin.hunt().itemMode()) {
                    if (plugin.hunt().isRunning() && plugin.hunt().playerHoldsTrophy(player)) {
                        plugin.hunt().assignBearer(player, false); // rejoined still holding a trophy
                    }
                } else {
                    plugin.hunt().reapplyVisualsIfBearer(player);
                }
            });
            plugin.hunt().tryAutoStart();
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        String name = player.getName();

        boolean tagged = plugin.combat().enabled() && plugin.combat().isTagged(id);
        boolean itemMode = plugin.hunt().itemMode();
        boolean bearer = plugin.hunt().isRunning() && plugin.hunt().isBearer(id);

        if (tagged) {
            // anti-relog: logging out in combat counts as a death
            if (itemMode && bearer) {
                plugin.hunt().dropTrophyNow(player); // eject trophy before the kill
            }
            plugin.hunt().broadcast(plugin.messages().line("combat.logout-death", "player", name));
            killQuietly(player);
            if (!itemMode) {
                plugin.hunt().handleBearerQuit(id, name);
            }
        } else if (itemMode) {
            if (bearer) {
                if (plugin.config().logoutPolicy == TrophyConfig.LogoutPolicy.DROP) {
                    plugin.hunt().dropTrophyNow(player);
                    plugin.hunt().broadcast(plugin.messages().line("bearer.logout-dropped", "player", name));
                } else {
                    plugin.hunt().onTrophyReleased(id); // keep: item stays with them, drop bearer status
                }
            }
        } else {
            plugin.hunt().handleBearerQuit(id, name);
        }
        if (itemMode) {
            plugin.hunt().leaves(player);
        }
        plugin.combat().clear(id);
    }

    private void killQuietly(Player player) {
        try {
            if (player.getHealth() > 0) {
                player.setHealth(0);
            }
        } catch (Throwable ignored) {
            // leaving player; death is best-effort
        }
    }
}
