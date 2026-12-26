package me.tearsmilk.bossfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.economy.Economy;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.service.Cores;
import me.tearsmilk.bossfy.service.ServiceModule;
import me.tearsmilk.bossfy.service.Stats;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final BossFyPlugin plugin;
    private final ServiceModule service;

    public PapiExpansion(BossFyPlugin plugin, ServiceModule service) {
        this.plugin = plugin;
        this.service = service;
    }

    @Override
    public String getIdentifier() {
        return "bossfy";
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

    /** KEY, KEY_ARENA for the things of a fight, top_ORDER_PLACE_name|value, price_CORE, core_CORE. */
    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String low = params.toLowerCase(Locale.ROOT);
        int split = low.indexOf('_');
        String key = split < 0 ? low : low.substring(0, split);
        String rest = split < 0 ? "" : low.substring(split + 1);
        Messages m = plugin.messages();
        switch (key) {
            case "next": {
                long next = plugin.cycle().nextIn();
                return rest.equals("seconds") ? String.valueOf(next) : next < 0 ? "-" : m.time(next);
            }
            case "queue":
                return String.valueOf(plugin.fights().queue().size());
            case "state":
                return service.places().state(rest.isEmpty() ? null : rest);
            case "running":
                return fight(player, rest) == null ? "no" : "yes";
            case "top":
                return top(rest);
            case "price":
            case "core": {
                Cores.Core c = service.cores().get(rest);
                return c == null ? null : key.equals("price") ? service.shop().price(c) : Messages.format(null, service.cores().name(c));
            }
            case "kills":
            case "wins":
            case "lasthits":
            case "total":
            case "rewards":
            case "balance":
                return player == null ? "" : own(player, key);
            default:
                return fight(player, key, rest);
        }
    }

    private String own(OfflinePlayer player, String key) {
        Stats.Row r = service.stats().of(player.getUniqueId(), "");
        switch (key) {
            case "kills": return String.valueOf(r.kills);
            case "wins": return String.valueOf(r.wins);
            case "lasthits": return String.valueOf(r.lastHits);
            case "total": return plugin.messages().number(r.damage);
            case "rewards": return String.valueOf(service.claims().count(player.getUniqueId()));
            default:
                Economy e = service.shop().economy("default");
                return e == null ? "" : service.shop().money(e, e.balance(player));
        }
    }

    private String top(String rest) {
        String[] p = rest.split("_");
        try {
            Stats.Order o = Stats.Order.valueOf(p[0].toUpperCase(Locale.ROOT));
            List<Stats.Row> all = service.stats().top(o);
            int place = Integer.parseInt(p[1]);
            if (place < 1 || place > all.size()) {
                return "-";
            }
            Stats.Row r = all.get(place - 1);
            return p.length > 2 && p[2].equals("name") ? r.name
                    : o == Stats.Order.KILLS ? String.valueOf(r.kills) : o == Stats.Order.WINS ? String.valueOf(r.wins) : plugin.messages().number(r.damage);
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    /** The one in this arena, or where the player stands, or any. */
    private Fight fight(OfflinePlayer player, String arena) {
        if (!arena.isEmpty()) {
            return plugin.fights().in(arena);
        }
        Fight any = null;
        for (Fight f : plugin.fights().all()) {
            if (player != null && f.isPresent(player.getUniqueId())) {
                return f;
            }
            any = any == null || f.active() && !any.active() ? f : any;
        }
        return any;
    }

    private String fight(OfflinePlayer player, String key, String arena) {
        Fight f = fight(player, arena);
        boolean share = key.equals("share") || key.equals("place") || key.equals("damage");
        if (share) {
            DamageLedger.Share s = f == null || player == null ? null : f.ledger.share(player.getUniqueId());
            return s == null ? key.equals("place") ? "-" : "0" : key.equals("share") ? plugin.messages().percent(s.part)
                    : key.equals("place") ? String.valueOf(s.place) : plugin.messages().number(s.damage);
        }
        String[] known = {"boss", "arena", "phase", "phases", "health", "max", "percent", "time", "players", "summoner"};
        for (String k : known) {
            if (k.equals(key)) {
                if (f == null) {
                    return "-";
                }
                String[] v = f.values();
                for (int i = 0; i < v.length; i += 2) {
                    if (v[i].equals(key)) {
                        return Messages.format(null, v[i + 1]);
                    }
                }
            }
        }
        return null;
    }
}
