package me.tearsmilk.eventyfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Phase;
import me.tearsmilk.eventyfy.event.Score;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.gui.UiModule;
import me.tearsmilk.eventyfy.loot.Seeds;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;

/** Loaded only when PlaceholderAPI is installed. The values may be asked for on any thread. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final EventyFyPlugin plugin;
    private final UiModule ui;
    private final String name;

    /** @param name what stands before the first line: %NAME_state% */
    public PapiExpansion(EventyFyPlugin plugin, UiModule ui, String name) {
        this.name = name;
        this.plugin = plugin;
        this.ui = ui;
    }

    @Override
    public String getIdentifier() {
        return name;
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

    /** Null = there is no such placeholder, it stays as it is written. */
    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String low = params.toLowerCase(Locale.ROOT);
        int split = low.indexOf('_');
        String key = split < 0 ? low : low.substring(0, split);
        String rest = split < 0 ? "" : low.substring(split + 1);
        switch (key) {
            case "state":
                return ui.state();
            case "next": {
                long next = plugin.cycle().nextIn();
                return rest.equals("seconds") ? String.valueOf(next) : next < 0 ? "-" : plugin.messages().time(next);
            }
            case "top":
                return top(rest);
            case "total":
            case "rank": {
                Stats.Stat s = Stats.Stat.of(rest);
                if (s == null) {
                    return null;
                }
                int place = player == null || key.equals("total") ? 0 : plugin.stats().place(player.getUniqueId(), s);
                return player == null ? "" : key.equals("rank") ? place == 0 ? "-" : String.valueOf(place) : ui.value(s, plugin.stats().get(player.getUniqueId(), s));
            }
            case "price": {
                Seeds.Seed s = plugin.loot().seeds().get(rest);
                return s == null ? null : s.sold ? ui.shop().price(s) : "-";
            }
            case "balance":
                return player == null ? "" : ui.balance(player);
            case "rewards":
                return player == null ? "" : String.valueOf(plugin.loot().claims().count(player.getUniqueId()));
            default:
                return event(player, low);
        }
    }

    /** Things of the present volcano. */
    private String event(OfflinePlayer player, String key) {
        Volcano v = plugin.volcanoes().current();
        if (v != null && (v.phase() == Phase.SEARCHING || v.phase() == Phase.OVER)) {
            v = null;
        }
        switch (key) {
            case "event":
                return v == null ? "-" : Messages.format(null, plugin.messages().plain("event." + v.kind.event.key()));
            case "active":
                return v == null ? "no" : "yes";
            case "coords":
                return v == null ? "-" : v.place().x + " " + v.place().y + " " + v.place().z;
            case "loot":
            case "place": {
                List<Score.Row> top = v == null || player == null ? null : v.score.top();
                for (int i = 0; top != null && i < top.size(); i++) {
                    if (top.get(i).player.equals(player.getUniqueId())) {
                        return String.valueOf(key.equals("loot") ? top.get(i).loot : i + 1);
                    }
                }
                return key.equals("loot") ? "0" : "-";
            }
            case "leader":
            case "leader_loot": {
                List<Score.Row> top = v == null ? null : v.score.top();
                return top == null || top.isEmpty() ? "-" : key.equals("leader") ? top.get(0).name : String.valueOf(top.get(0).loot);
            }
            case "kind":
            case "world":
            case "x":
            case "y":
            case "z":
            case "phase":
            case "time":
            case "players": {
                if (v == null) {
                    return key.equals("players") ? "0" : "-";
                }
                String[] values = plugin.volcanoes().values(v);
                for (int i = 0; i < values.length; i += 2) {
                    if (values[i].equals(key)) {
                        return Messages.format(null, values[i + 1]);
                    }
                }
                return null;
            }
            default:
                return null;
        }
    }

    /** STAT_PLACE_name, STAT_PLACE_value */
    private String top(String rest) {
        String[] p = rest.split("_");
        Stats.Stat s = Stats.Stat.of(p[0]);
        if (s == null || p.length < 2 || !p[1].matches("\\d{1,6}")) {
            return null;
        }
        List<Stats.Row> all = plugin.stats().top(s);
        int place = Integer.parseInt(p[1]);
        if (place < 1 || place > all.size()) {
            return "-";
        }
        Stats.Row r = all.get(place - 1);
        return p.length > 2 && p[2].equals("name") ? r.name : ui.value(s, r.value);
    }
}
