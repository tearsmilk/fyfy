package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The first minutes on the server without PvP. Time is counted by the vanilla play time statistic. */
public final class Newbies {

    private final RelogFyPlugin plugin;
    /** When the play time was zero, on the {@link Tag#now()} clock. */
    private final Map<UUID, Long> started = new ConcurrentHashMap<>();

    public Newbies(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Call on the thread that owns the player. */
    public void join(Player player) {
        started.put(player.getUniqueId(), Tag.now() - player.getStatistic(Statistic.PLAY_ONE_MINUTE) * 50L);
    }

    public void quit(Player player) {
        started.remove(player.getUniqueId());
    }

    /** @return minutes of protection left, rounded up; 0 when there is none */
    public int minutesLeft(UUID player) {
        int minutes = plugin.settings().newbieMinutes;
        Long start = started.get(player);
        if (minutes <= 0 || start == null || plugin.stats().pvpAccepted(player)) {
            return 0;
        }
        long left = start + minutes * 60_000L - Tag.now();
        return left <= 0 ? 0 : (int) ((left + 59_999L) / 60_000L);
    }
}
