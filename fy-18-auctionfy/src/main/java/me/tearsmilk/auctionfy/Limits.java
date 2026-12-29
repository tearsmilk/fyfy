package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.hook.Yumi;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.Locale;
import java.util.Set;

/** What a player may. */
public final class Limits {

    private static final String LOTS = "auctionfy.limit.";
    private final AuctionFyPlugin plugin;

    Limits(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** How many things he can have on sale at once: the most of what everybody has, his groups, and permissions auctionfy.limit.NUMBER. */
    public int lots(Player p) {
        int most = Math.max(0, plugin.getConfig().getInt("limits.default", 4));
        ConfigurationSection groups = plugin.getConfig().getConfigurationSection("limits.groups");
        Set<String> his = Yumi.groups(p.getUniqueId());
        for (String g : groups == null ? Set.<String>of() : groups.getKeys(false)) {
            if (his.contains(g.toLowerCase(Locale.ROOT))) {
                most = Math.max(most, groups.getInt(g));
            }
        }
        for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
            String node = i.getPermission().toLowerCase(Locale.ROOT);
            if (i.getValue() && node.startsWith(LOTS) && node.substring(LOTS.length()).matches("\\d{1,5}")) {
                most = Math.max(most, Integer.parseInt(node.substring(LOTS.length())));
            }
        }
        return most;
    }

    /** Longer on sale and longer in the box. */
    public boolean longer(Player p) {
        return p.hasPermission("auctionfy.long");
    }

    public boolean mayAuto(Player p) {
        return p.hasPermission("auctionfy.auto");
    }

    private long hours(String path, long def) {
        return Math.max(1, Math.round(plugin.getConfig().getDouble(path, def) * 3600));
    }

    /** The most time a lot of his can be on sale, seconds. */
    public long seconds(Player p) {
        return longer(p) ? hours("market.long-hours", 24) : hours("market.hours", 12);
    }

    /** When he says nothing about the time: the same for everybody. */
    public long usual(Player p) {
        return Math.min(seconds(p), hours("market.hours", 12));
    }

    /** How long it waits in his box, seconds. */
    public long keep(Player p) {
        return longer(p) ? hours("keep.long-hours", 48) : hours("keep.hours", 24);
    }

    long pebbleSeconds() {
        return Math.max(60, Math.round(plugin.getConfig().getDouble("pebbles.minutes", 30) * 60));
    }

    long pebbleKeep() {
        return hours("pebbles.keep-hours", 3);
    }
}
