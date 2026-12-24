package me.tearsmilk.rainfy.command;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.EndReason;
import me.tearsmilk.rainfy.api.StartResult;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.Protection;
import me.tearsmilk.rainfy.core.QueuedRain;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.core.RainQueue;
import me.tearsmilk.rainfy.core.Rains;
import me.tearsmilk.rainfy.hook.WorldGuardHook;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;
import me.tearsmilk.rainfy.zone.Zone;
import me.tearsmilk.rainfy.zone.Zones;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** start, stop, list, info, queue, zone, umbrella, reload, help. */
public final class CoreCommands {

    private final RainFyPlugin plugin;
    /** Two corners per player for /rain zone cuboid. */
    private final Map<UUID, Location[]> corners = new ConcurrentHashMap<>();

    public CoreCommands(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void register(RainCommand c) {
        c.add("help", null, (s, a) -> plugin.messages().sendList(s, s.hasPermission("rainfy.admin") ? "help.admin" : "help.player"), null);
        c.add("list", "rainfy.list", (s, a) -> list(s), null);
        c.add("info", "rainfy.list", (s, a) -> info(s), null);
        c.add("start", "rainfy.start", this::start, (s, a) -> a.length == 2 ? with(ids(), "random") : a.length == 3 ? with(zoneIds(), "-")
                : a.length == 4 ? Arrays.asList("60s", "3m", "10m") : a.length == 5 ? Collections.singletonList("now") : none());
        c.add("stop", "rainfy.stop", this::stop, (s, a) -> a.length == 2 ? with(activeZones(), "all") : none());
        c.add("queue", "rainfy.queue", this::queue, (s, a) -> a.length == 2 ? Arrays.asList("list", "add", "remove", "clear")
                : a.length == 3 && a[1].equalsIgnoreCase("remove") ? places() : a.length == 3 && a[1].equalsIgnoreCase("add") ? ids() : a.length == 4 && a[1].equalsIgnoreCase("add") ? zoneIds() : none());
        c.add("zone", "rainfy.zone", this::zone, this::completeZone);
        c.add("umbrella", "rainfy.umbrella", this::umbrella, (s, a) -> a.length == 2 ? players() : none());
        c.add("reload", "rainfy.reload", (s, a) -> plugin.sched().runGlobal(() -> {
            plugin.reloadAll();
            plugin.messages().send(s, "general.reloaded", "count", String.valueOf(plugin.rains().all().size()));
        }), null);
    }

    // ------------------------------------------------------------------ rains

    private void list(CommandSender s) {
        for (Rain r : plugin.rains().all()) {
            s.sendMessage(plugin.messages().get("list.line", "id", r.id, "rain", Rains.name(r),
                    "rarity", plugin.messages().plain("rarity." + r.rarity.key()), "duration", Times.clock(r.maxDurationSeconds())));
        }
    }

    private void info(CommandSender s) {
        if (plugin.service().active().isEmpty()) {
            plugin.messages().send(s, "info.nothing");
        }
        for (ActiveRain r : plugin.service().active()) {
            plugin.messages().send(s, r.running() ? "info.running" : "info.announced", "rain", r.name(), "zone", r.zoneName(),
                    "time", Times.clock(r.secondsLeft()), "players", String.valueOf(r.players().size()));
        }
        int next = plugin.service().secondsUntilAuto();
        if (next >= 0) {
            plugin.messages().send(s, "info.next", "time", Times.clock(next));
        }
    }

    /** /rain start id|random [zone|-] [duration] [now] */
    private void start(CommandSender s, String[] a) {
        if (a.length < 2) {
            plugin.messages().send(s, "start.usage");
            return;
        }
        String zone = a.length > 2 && !a[2].equals("-") ? a[2] : null;
        int duration = a.length > 3 ? Times.ticks(a[3], 0) : 0;
        boolean now = a[a.length - 1].equalsIgnoreCase("now");
        if (zone != null && zone.equalsIgnoreCase("now")) {
            zone = null;
        }
        String where = zone;
        plugin.sched().runGlobal(() -> {
            Rain rain = a[1].equalsIgnoreCase("random") ? plugin.rains().random(r -> where != null || plugin.service().zone(r, null) != null)
                    : plugin.rains().get(a[1]);
            StartResult result = plugin.service().start(rain, where, duration, !now, null, s.getName());
            plugin.messages().send(s, "start." + result.name().toLowerCase(Locale.ROOT).replace('_', '-'),
                    "rain", rain == null ? a[1] : Rains.name(rain), "zone", where == null ? "" : where);
        });
    }

    private void stop(CommandSender s, String[] a) {
        plugin.sched().runGlobal(() -> {
            int n = 0;
            for (ActiveRain r : plugin.service().active()) {
                if (a.length < 2 || a[1].equalsIgnoreCase("all") || r.zone().equalsIgnoreCase(a[1]) || r.id().equalsIgnoreCase(a[1])) {
                    plugin.service().stop(r, EndReason.STOPPED);
                    n++;
                }
            }
            plugin.messages().send(s, n > 0 ? "stop.done" : "info.nothing", "count", String.valueOf(n));
        });
    }

    private void queue(CommandSender s, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "list";
        List<QueuedRain> all = plugin.queue().all();
        switch (what) {
            case "add": {
                Rain rain = a.length > 2 ? plugin.rains().get(a[2]) : null;
                String zone = a.length > 3 && !a[3].equals("-") ? a[3] : null;
                if (a.length < 3) {
                    plugin.messages().send(s, "queue.usage");
                } else if (rain == null) {
                    plugin.messages().send(s, "start.unknown-rain", "rain", a[2]);
                } else if (zone != null && plugin.zones().resolve(zone) == null) {
                    plugin.messages().send(s, "start.unknown-zone", "zone", zone);
                } else {
                    RainQueue.Result result = plugin.queue().offer(new QueuedRain(rain.id, zone, null, null, 0, null), () -> true, () -> { });
                    plugin.messages().send(s, result == RainQueue.Result.ACCEPTED ? "queue.added" : "queue.full",
                            "rain", Rains.name(rain), "place", String.valueOf(plugin.queue().size()));
                }
                break;
            }
            case "remove": {
                int n = a.length > 2 ? (int) Ranges.roll(a[2], 0) : 0;
                plugin.sched().runGlobal(() -> { // orders are started on this thread too, so none is both started and refunded
                    boolean done = n >= 1 && n <= all.size() && plugin.queue().remove(all.get(n - 1));
                    if (done) {
                        plugin.shop().purchases().refund(all.get(n - 1));
                    }
                    plugin.messages().send(s, done ? "queue.removed" : "queue.no-such", "place", String.valueOf(n));
                });
                break;
            }
            case "clear":
                plugin.sched().runGlobal(() -> {
                    int n = 0;
                    for (QueuedRain q : all) {
                        if (plugin.queue().remove(q)) {
                            plugin.shop().purchases().refund(q);
                            n++;
                        }
                    }
                    plugin.messages().send(s, "queue.cleared", "count", String.valueOf(n));
                });
                break;
            default:
                if (all.isEmpty()) {
                    plugin.messages().send(s, "queue.empty");
                }
                for (int i = 0; i < all.size(); i++) {
                    QueuedRain q = all.get(i);
                    Rain rain = plugin.rains().get(q.rain);
                    s.sendMessage(plugin.messages().get(plugin.shop().purchases().stuck(q) ? "queue.stuck" : "queue.line", "place", String.valueOf(i + 1), "rain", rain == null ? q.rain : Rains.name(rain),
                            "zone", rain == null ? "-" : plugin.shop().purchases().place(rain, q.zone), "buyer", q.buyerName == null ? "-" : q.buyerName));
                }
        }
    }

    private void umbrella(CommandSender s, String[] a) {
        Player target = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : s instanceof Player ? (Player) s : null;
        if (target == null) {
            plugin.messages().send(s, a.length > 1 ? "general.no-player" : "general.player-only");
            return;
        }
        plugin.sched().run(target, () -> {
            for (ItemStack left : target.getInventory().addItem(Protection.umbrella(plugin)).values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), left);
            }
            plugin.messages().send(s, "umbrella.given", "player", target.getName());
        });
    }

    // ------------------------------------------------------------------ zones

    private void zone(CommandSender s, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (what.equals("list")) {
            for (Zone z : plugin.zones().saved()) {
                s.sendMessage(plugin.messages().get("zone.line", "id", z.id, "zone", z.name));
            }
            if (plugin.zones().saved().isEmpty()) {
                plugin.messages().send(s, "zone.none");
            }
            return;
        }
        if (what.equals("delete") && a.length > 2) {
            plugin.messages().send(s, plugin.zones().delete(a[2]) ? "zone.deleted" : "zone.unknown", "zone", a[2]);
            return;
        }
        if (what.equals("region") && a.length > 3) { // needs no player
            saveRegion(s, a);
            return;
        }
        if (!(s instanceof Player)) {
            plugin.messages().send(s, what.matches("pos1|pos2|cuboid|radius") ? "general.player-only" : "zone.usage");
            return;
        }
        Player p = (Player) s;
        Location at = p.getLocation();
        if (what.equals("pos1") || what.equals("pos2")) {
            corners.computeIfAbsent(p.getUniqueId(), k -> new Location[2])[what.equals("pos1") ? 0 : 1] = at;
            plugin.messages().send(s, "zone.corner", "number", what.substring(3), "x", String.valueOf(at.getBlockX()), "z", String.valueOf(at.getBlockZ()));
        } else if (what.equals("cuboid") && a.length > 2) {
            Location[] c = corners.get(p.getUniqueId());
            if (c == null || c[0] == null || c[1] == null || c[0].getWorld() != c[1].getWorld()) {
                plugin.messages().send(s, "zone.no-corners");
            } else if (freeId(s, a[2])) {
                saved(s, a[2], plugin.zones().saveCuboid(a[2], name(a, 3), c[0], c[1]));
            }
        } else if (what.equals("radius") && a.length > 3 && Ranges.roll(a[3], 0) > 0) {
            if (freeId(s, a[2])) {
                saved(s, a[2], plugin.zones().saveRadius(a[2], name(a, 4), at, Ranges.roll(a[3], 0)));
            }
        } else {
            plugin.messages().send(s, "zone.usage");
        }
    }

    /** /rain zone region id rg1,rg2 [name]; the world is the player's own, any world for the console */
    private void saveRegion(CommandSender s, String[] a) {
        World world = s instanceof Player ? ((Player) s).getWorld() : null;
        List<String> regions = Arrays.asList(a[3].toLowerCase(Locale.ROOT).split(","));
        for (String region : regions) {
            boolean found = false;
            for (World w : world == null ? Bukkit.getWorlds() : Collections.singletonList(world)) {
                found |= WorldGuardHook.exists(region, w);
            }
            if (!found) {
                plugin.messages().send(s, WorldGuardHook.available() ? "zone.no-region" : "zone.no-worldguard", "region", region);
                return;
            }
        }
        if (freeId(s, a[2])) {
            saved(s, a[2], plugin.zones().saveRegions(a[2], name(a, 4), world == null ? null : world.getName(), regions));
        }
    }

    private boolean freeId(CommandSender s, String id) {
        if (!Zones.validId(id)) {
            plugin.messages().send(s, "zone.bad-id");
            return false;
        }
        return true;
    }

    private void saved(CommandSender s, String id, boolean done) {
        plugin.messages().send(s, done ? "zone.saved" : "general.error", "zone", id);
    }

    private static String name(String[] a, int from) {
        return a.length > from ? String.join(" ", Arrays.copyOfRange(a, from, a.length)) : a[2];
    }

    private List<String> completeZone(CommandSender s, String[] a) {
        if (a.length == 2) {
            return Arrays.asList("pos1", "pos2", "cuboid", "radius", "region", "delete", "list");
        }
        if (a.length == 3) {
            List<String> out = new ArrayList<>();
            for (Zone z : plugin.zones().saved()) {
                out.add(z.id);
            }
            return out;
        }
        return a.length == 4 && a[1].equalsIgnoreCase("region") ? regions() : none();
    }

    // ------------------------------------------------------------------ lists for tab completion

    private static List<String> none() {
        return Collections.emptyList();
    }

    private static List<String> with(List<String> list, String extra) {
        List<String> out = new ArrayList<>(list);
        out.add(extra);
        return out;
    }

    public List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Rain r : plugin.rains().all()) {
            out.add(r.id);
        }
        return out;
    }

    public static List<String> players() {
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            out.add(p.getName());
        }
        return out;
    }

    private List<String> places() {
        List<String> out = new ArrayList<>();
        for (int i = 1; i <= plugin.queue().size(); i++) {
            out.add(String.valueOf(i));
        }
        return out;
    }

    private List<String> activeZones() {
        List<String> out = new ArrayList<>();
        for (ActiveRain r : plugin.service().active()) {
            out.add(r.zone());
        }
        return out;
    }

    private static List<String> regions() {
        List<String> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            out.addAll(WorldGuardHook.ids(w));
        }
        return out;
    }

    /** Everything that can be written as a zone. */
    public List<String> zoneIds() {
        List<String> out = new ArrayList<>();
        out.add("global");
        for (Zone z : plugin.zones().saved()) {
            out.add(z.id);
        }
        for (World w : Bukkit.getWorlds()) {
            out.add("world:" + w.getName());
        }
        for (String r : regions()) {
            out.add("region:" + r);
        }
        return out;
    }
}
