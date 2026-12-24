package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.hook.WorldGuardHook;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Set;

/** Where the buyer works: everywhere, or only in some worlds and regions. */
public final class Places {

    private final BuyerFyPlugin plugin;
    private final WorldGuardHook regions;

    public Places(BuyerFyPlugin plugin) {
        this.plugin = plugin;
        this.regions = new WorldGuardHook(plugin.getLogger());
    }

    /** @return null when he may sell here, otherwise the text that says why not */
    public String why(Player p) {
        List<String> worlds = plugin.getConfig().getStringList("where.worlds");
        if (!worlds.isEmpty() && worlds.stream().noneMatch(w -> w.equalsIgnoreCase(p.getWorld().getName()))) {
            return "general.not-here";
        }
        List<String> wanted = plugin.getConfig().getStringList("where.regions");
        if (wanted.isEmpty()) {
            return null;
        }
        Set<String> here = regions.regions(p.getLocation());
        return wanted.stream().anyMatch(r -> here.contains(r.toLowerCase(java.util.Locale.ROOT))) ? null : "general.not-here";
    }
}
