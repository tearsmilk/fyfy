package me.tearsmilk.totemsfy.listener;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;

/** Income of the built-in economy, so it is usable without any other plugin. */
public final class RewardListener implements Listener {

    private final TotemsFyPlugin plugin;

    public RewardListener(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null || killer.equals(event.getEntity()) || plugin.summons().isSummon(event.getEntity())) {
            return;
        }
        double reward = plugin.getConfig().getDouble(event.getEntity() instanceof Player
                ? "economy.builtin.player-kill" : "economy.builtin.monster-kill", 0D);
        if (reward > 0 && (event.getEntity() instanceof Player || event.getEntity() instanceof Monster)
                && plugin.economy().resolve(null) == plugin.economy().builtIn()) {
            plugin.economy().builtIn().deposit(killer, reward);
        }
    }
}
