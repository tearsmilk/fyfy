package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.api.RelogFyApi;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.stats.Stats;
import org.bukkit.entity.Player;

import java.util.UUID;

/** The public API on top of the services. */
public final class ApiImpl implements RelogFyApi {

    private final RelogFyPlugin plugin;

    public ApiImpl(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean isTagged(UUID player) {
        return plugin.combat().get(player) != null;
    }

    @Override
    public int getSecondsLeft(UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? 0 : tag.secondsLeft();
    }

    @Override
    public UUID getOpponent(UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? null : tag.opponent();
    }

    @Override
    public String getOpponentName(UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? null : tag.opponentName();
    }

    @Override
    public TagCause getCause(UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? null : tag.cause();
    }

    @Override
    public void tag(Player player, Player opponent, int seconds) {
        plugin.sched().run(player, () -> plugin.combat().tag(player, opponent == null ? null : opponent.getUniqueId(),
                opponent == null ? null : opponent.getName(), TagCause.API, seconds));
    }

    @Override
    public void untag(Player player) {
        plugin.sched().run(player, () -> plugin.combat().untag(player, RelogUntagEvent.Reason.API));
    }

    @Override
    public int getKills(UUID player) {
        return plugin.stats().get(player, Stats.Kind.KILLS);
    }

    @Override
    public int getDeaths(UUID player) {
        return plugin.stats().get(player, Stats.Kind.DEATHS);
    }

    @Override
    public int getCombatLogs(UUID player) {
        return plugin.stats().get(player, Stats.Kind.LOGS);
    }
}
