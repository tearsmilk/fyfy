package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.action.Actions;
import me.tearsmilk.relogfy.api.RelogKillEvent;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Deaths in combat: statistics, reward, hooks. */
public final class KillListener implements Listener {

    private final RelogFyPlugin plugin;
    private final Map<String, Long> rewarded = new ConcurrentHashMap<>();

    public KillListener(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (plugin.leaving().isKilling(victim.getUniqueId())) {
            return; // the leave service counts this one itself
        }
        Tag tag = plugin.combat().get(victim.getUniqueId());
        if (tag == null) {
            return;
        }
        Player killer = victim.getKiller();
        boolean direct = killer != null && !killer.equals(victim);
        UUID killerId = direct ? killer.getUniqueId() : tag.opponent();
        String killerName = direct ? killer.getName() : tag.opponentName();
        plugin.combat().untag(victim, RelogUntagEvent.Reason.DEATH);
        count(victim.getUniqueId(), victim.getName(), killerId, killerName, false, victim.getLocation());
    }

    /**
     * @param killerId null when there was no player opponent
     * @param at       where he or his body died, or where he was last seen
     */
    public void count(UUID victimId, String victimName, UUID killerId, String killerName, boolean byLeaving, Location at) {
        plugin.stats().addDeath(victimId, victimName);
        if (killerId != null) {
            plugin.stats().addKill(killerId, killerName);
        }
        Bukkit.getPluginManager().callEvent(new RelogKillEvent(victimId, victimName, killerId, killerName, byLeaving));
        plugin.combat().fallen(victimId);
        Settings s = plugin.settings();
        Player killer = killerId == null ? null : Bukkit.getPlayer(killerId);
        if (killer != null) {
            reward(s, killer, victimId, victimName);
        }
        plugin.actions().run(s.onKill, Bukkit.getPlayer(victimId), victimId, killerId, Actions.place(at, "player", victimName,
                "opponent", killerName == null ? plugin.messages().plain("display.no-opponent") : killerName, "time", "0", "cause", ""));
    }

    private void reward(Settings s, Player killer, UUID victim, String victimName) {
        if (!s.reward || s.rewardMoney <= 0D) {
            return;
        }
        String pair = killer.getUniqueId() + ":" + victim;
        long now = Tag.now();
        rewarded.values().removeIf(until -> until <= now);
        if (rewarded.putIfAbsent(pair, now + s.rewardPauseMillis) != null) {
            return;
        }
        if (plugin.money().give(killer, s.rewardMoney, s.rewardCurrency)) {
            plugin.messages().send(killer, "kill.reward", "player", victimName,
                    "money", plugin.money().format(s.rewardMoney, s.rewardCurrency));
        }
    }
}
