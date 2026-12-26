package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.Clicks;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /tpa, /tpahere, /tpaccept, /tpdeny, /tptoggle. */
final class Calls {

    private static final class Call {
        final UUID from;
        final String name;
        /** true: the one who is asked shall come */
        final boolean here;
        final long until;

        Call(Player from, boolean here, long until) {
            this.from = from.getUniqueId();
            this.name = from.getName();
            this.here = here;
            this.until = until;
        }
    }

    private final StartyFyPlugin plugin;
    private final BaseModule base;
    private final NamespacedKey closed;
    /** who is asked -> who asks -> what */
    private final Map<UUID, Map<UUID, Call>> calls = new ConcurrentHashMap<>();

    Calls(StartyFyPlugin plugin, BaseModule base) {
        this.plugin = plugin;
        this.base = base;
        closed = Brand.key("tpa_closed");
    }

    void ask(Player p, String[] args, boolean here) {
        Player o = base.online(p, args[0]);
        if (o == null) {
            return;
        }
        if (o == p) {
            plugin.messages().send(p, "tpa.self");
            return;
        }
        if (o.getPersistentDataContainer().has(closed, PersistentDataType.BYTE) && !p.hasPermission("startyfy.tpa.force") || plugin.ignores(o.getUniqueId(), p.getUniqueId())) {
            plugin.messages().send(p, "tpa.closed", "player", o.getName());
            return;
        }
        long now = System.currentTimeMillis();
        Map<UUID, Call> his = calls.computeIfAbsent(o.getUniqueId(), k -> new ConcurrentHashMap<>());
        Call old = his.get(p.getUniqueId());
        if (old != null && old.until > now && old.here == here) {
            plugin.messages().send(p, "tpa.asked-already", "player", o.getName());
            return;
        }
        his.put(p.getUniqueId(), new Call(p, here, now + base.callSeconds * 1000L));
        plugin.messages().send(p, "tpa.asked", "player", o.getName(), "time", plugin.messages().time(base.callSeconds));
        plugin.messages().send(o, here ? "tpa.question-here" : "tpa.question", "player", p.getName());
        Clicks.send(o, plugin.messages().get("tpa.accept"), "/" + Brand.command("tpaccept ") + p.getName(), plugin.messages().get("tpa.accept-hint"),
                "  ", plugin.messages().get("tpa.deny"), "/" + Brand.command("tpdeny ") + p.getName(), plugin.messages().get("tpa.deny-hint"));
    }

    /** Takes the call out; the last one when no name is given. */
    private Call take(Player p, String[] args) {
        Map<UUID, Call> mine = calls.get(p.getUniqueId());
        Call found = null;
        if (mine != null) {
            long now = System.currentTimeMillis();
            mine.values().removeIf(c -> c.until < now);
            for (Call c : mine.values()) {
                if (args.length > 0 ? c.name.equalsIgnoreCase(args[0]) : found == null || c.until > found.until) {
                    found = c;
                }
            }
            if (found != null && !mine.remove(found.from, found)) {
                found = null;
            }
        }
        if (found == null) {
            plugin.messages().send(p, "tpa.nobody");
        }
        return found;
    }

    void accept(Player p, String[] args) {
        Call c = take(p, args);
        Player o = c == null ? null : Bukkit.getPlayer(c.from);
        if (c == null) {
            return;
        }
        if (o == null) {
            plugin.messages().send(p, "command.no-player", "player", c.name);
            return;
        }
        plugin.messages().send(p, "tpa.accepted", "player", o.getName());
        plugin.messages().send(o, "tpa.accepted-by", "player", p.getName());
        Player goes = c.here ? p : o;
        Player stays = c.here ? o : p;
        plugin.sched().with(stays, () -> {
            Location to = stays.getLocation();
            plugin.sched().with(goes, () -> plugin.travel().go(goes, to, () -> plugin.messages().send(goes, "tpa.here", "player", stays.getName())));
        });
    }

    void deny(Player p, String[] args) {
        Call c = take(p, args);
        if (c != null) {
            plugin.messages().send(p, "tpa.denied", "player", c.name);
            Player o = Bukkit.getPlayer(c.from);
            if (o != null) {
                plugin.messages().send(o, "tpa.denied-by", "player", p.getName());
            }
        }
    }

    void toggle(Player p) {
        boolean off = p.getPersistentDataContainer().has(closed, PersistentDataType.BYTE);
        if (off) {
            p.getPersistentDataContainer().remove(closed);
        } else {
            p.getPersistentDataContainer().set(closed, PersistentDataType.BYTE, (byte) 1);
        }
        plugin.messages().send(p, off ? "tpa.on" : "tpa.off");
    }

    void left(UUID id) {
        calls.remove(id);
        calls.values().forEach(m -> m.remove(id));
    }
}
