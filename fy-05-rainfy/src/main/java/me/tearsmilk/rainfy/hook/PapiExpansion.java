package me.tearsmilk.rainfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.QueuedRain;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.core.Rains;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.util.Colors;
import me.tearsmilk.rainfy.util.Times;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * %rainfy_...%, loaded only when PlaceholderAPI is installed.
 * rain_*: the rain the player stands in. now_*: any rain of the server, for scoreboards of the whole server.
 */
public final class PapiExpansion extends PlaceholderExpansion {

    private final RainFyPlugin plugin;

    public PapiExpansion(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "rainfy";
    }

    @Override
    public String getAuthor() {
        return "tearsmilk";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String p = params.toLowerCase(Locale.ROOT);
        Player online = player == null ? null : player.getPlayer();
        ActiveRain here = online == null ? null : plugin.tracker().rainOf(online);
        switch (p) {
            case "balance": {
                Economy e = plugin.economy().resolve(null);
                return e == null || player == null ? "" : plugin.economy().money(e, e.balance(player));
            }
            case "next": {
                int next = plugin.service().secondsUntilAuto();
                return next < 0 ? "-" : Times.clock(next);
            }
            case "queue":
                return String.valueOf(plugin.queue().size());
            case "queue_next": {
                List<QueuedRain> all = plugin.queue().all();
                Rain r = all.isEmpty() ? null : plugin.rains().get(all.get(0).rain);
                return r == null ? "-" : Rains.name(r);
            }
            case "queue_place": {
                int place = player == null ? 0 : plugin.shop().purchases().place(player.getUniqueId());
                return place == 0 ? "-" : String.valueOf(place);
            }
            case "score":
                return here == null ? "0" : String.valueOf(here.score(player.getUniqueId()));
            default:
        }
        if (p.equals("rain") || p.startsWith("rain_")) {
            return rain(here, p.substring(4));
        }
        if (p.equals("now") || p.startsWith("now_")) {
            ActiveRain any = here;
            for (ActiveRain r : plugin.service().active()) {
                any = any == null ? r : any;
            }
            return rain(any, p.substring(3));
        }
        if (p.matches("top_(name|score)_\\d{1,3}")) {
            int place = Integer.parseInt(p.substring(p.lastIndexOf('_') + 1));
            List<UUID> top = here == null ? null : here.top();
            if (top == null || place < 1 || place > top.size()) {
                return "-";
            }
            return p.startsWith("top_name") ? here.nameOf(top.get(place - 1)) : String.valueOf(here.score(top.get(place - 1)));
        }
        int split = p.indexOf('_');
        Rain r = split < 0 ? null : plugin.rains().get(p.substring(split + 1));
        if (r == null) {
            return null;
        }
        switch (p.substring(0, split)) {
            case "name":
                return Rains.name(r);
            case "price":
                return plugin.shop().purchases().price(r);
            case "canbuy":
                return online != null && plugin.shop().purchases().problem(online, r, null) == null ? "yes" : "no";
            case "active":
                for (ActiveRain a : plugin.service().active()) {
                    if (a.id().equals(r.id)) {
                        return "yes";
                    }
                }
                return "no";
            default:
                return null;
        }
    }

    /** @param what "", _id, _time, _zone, _players, _rarity or _buyer */
    private String rain(ActiveRain r, String what) {
        switch (what) {
            case "":
                return r == null ? "-" : r.name();
            case "_id":
                return r == null ? "-" : r.id();
            case "_time":
                return r == null ? "-" : Times.clock(r.secondsLeft());
            case "_zone":
                return r == null ? "-" : r.zoneName();
            case "_players":
                return r == null ? "0" : String.valueOf(r.players().size());
            case "_rarity":
                return r == null ? "-" : Colors.parse(plugin.messages().plain("rarity." + r.rarity()));
            case "_buyer":
                return r == null || r.buyer() == null ? "-" : r.buyer();
            default:
                return null;
        }
    }
}
