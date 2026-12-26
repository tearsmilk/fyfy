package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Times;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is in which rain and who is covered. pulse() runs for every player on that player's own thread;
 * a player belongs to one rain at a time, that of the zone with the highest priority.
 */
public final class PlayerTracker implements Listener {

    /** Ticks between two pulses of a player. */
    public static final int PULSE = 5;

    public enum Cover { NONE, ROOF, ITEM }

    /** Written by the player's thread only. */
    public static final class State {
        volatile ActiveRain rain;
        volatile Cover cover = Cover.NONE;
        /** The enter event has passed; false during the countdown or when it was cancelled. */
        volatile boolean entered;
        boolean refused;
        BossBar bar;
        String shown = "";
        int enteredAt;
        int wornAt;
        /** Age of the rain when a block last ran, by block. The same map as in the rain. */
        final Map<Block, Integer> ran;
        double dropBudget;

        // what was set before us
        boolean weatherTouched;
        WeatherType oldWeather;
        boolean timeTouched;
        boolean oldRelative;
        long oldOffset;
        /** The client forgets the personal weather when it is sent to another world. */
        WeatherType weather;
        World weatherWorld;

        State(ActiveRain rain, UUID player) {
            this.rain = rain;
            this.ran = rain.ran.computeIfAbsent(player, k -> new HashMap<>());
        }

        public ActiveRain rain() {
            return entered ? rain : null;
        }

        public Cover cover() {
            return cover;
        }
    }

    private final RainFyPlugin plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    public PlayerTracker(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @return null when no rain concerns the player */
    public State state(Player player) {
        return states.get(player.getUniqueId());
    }

    /** The rain that works for the player now, or null. */
    public ActiveRain rainOf(Player player) {
        State s = states.get(player.getUniqueId());
        return s == null ? null : s.rain();
    }

    boolean idle() {
        return states.isEmpty();
    }

    private ActiveRain choose(Player p) {
        if (p.getGameMode() == GameMode.SPECTATOR || p.hasPermission("rainfy.bypass")) {
            return null;
        }
        Location at = p.getLocation();
        ActiveRain best = null;
        for (ActiveRain r : plugin.service().active()) {
            if (!r.ended() && r.contains(at) && (best == null || r.running() && !best.running()
                    || r.running() == best.running() && r.zone.priority > best.zone.priority)) {
                best = r;
            }
        }
        return best;
    }

    void pulse(Player p) {
        UUID id = p.getUniqueId();
        State s = states.get(id);
        ActiveRain now = p.isOnline() ? choose(p) : null;
        if (s != null && s.rain != now) {
            leave(p, s);
            s = null;
        }
        if (now == null) {
            return;
        }
        if (s == null) {
            s = new State(now, id);
            states.put(id, s);
        }
        bar(p, s, now);
        if (!now.running() || s.refused) {
            return;
        }
        if (!s.entered && (p.isDead() || !enter(p, s, now))) {
            return;
        }
        if (!p.isDead()) {
            if (s.weatherTouched && s.weatherWorld != p.getWorld()) {
                weather(p, s.weather);
            }
            weatherOf(p, s, now);
        }
    }

    private boolean enter(Player p, State s, ActiveRain r) {
        RainContext ctx = new RainContext(r, Trigger.ON_PLAYER_ENTER).player(p);
        if (!plugin.dispatcher().event(ctx)) {
            s.refused = true;
            clearBar(s);
            return false;
        }
        s.entered = true;
        Integer first = r.entered.putIfAbsent(p.getUniqueId(), r.age); // join-grace is given once per rain
        s.enteredAt = first == null ? r.age : first;
        r.inside.add(p.getUniqueId());
        r.names.put(p.getUniqueId(), p.getName());
        if (r.phase == ActiveRain.Phase.ENDED) { // ended on another thread in between
            leave(p, s);
            return false;
        }
        if (r.rain.weather.equals("rain")) {
            weather(p, WeatherType.DOWNFALL);
        } else if (r.rain.weather.equals("clear")) {
            weather(p, WeatherType.CLEAR);
        }
        if (r.rain.time >= 0) {
            time(p, r.rain.time);
        }
        plugin.service().tell(p, r, "enter");
        plugin.dispatcher().actions(r, ctx, r.rain.blocks(Trigger.ON_PLAYER_ENTER));
        return true;
    }

    /** Take the player out of his rain and put everything visible back. Player's thread. */
    private void leave(Player p, State s) {
        states.remove(p.getUniqueId(), s);
        clearBar(s);
        restore(p, s);
        ActiveRain r = s.rain;
        r.inside.remove(p.getUniqueId());
        if (s.entered && r.running()) {
            plugin.service().tell(p, r, "leave");
            plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_PLAYER_LEAVE).player(p));
        }
    }

    /** The rain has ended or the plugin stops: no leave event. Player's thread. */
    void release(Player p, ActiveRain r) {
        State s = states.get(p.getUniqueId());
        if (s != null && (r == null || s.rain == r)) {
            states.remove(p.getUniqueId(), s);
            clearBar(s);
            restore(p, s);
            s.rain.inside.remove(p.getUniqueId());
        }
    }

    /** Everything that happens to a living player who is in the rain. */
    private void weatherOf(Player p, State s, ActiveRain r) {
        int age = r.age;
        Cover before = s.cover;
        Cover cover = cover(p, r);
        s.cover = cover;
        boolean grace = age - s.enteredAt < Times.ticks(plugin.getConfig().getString("limits.join-grace"), 60);
        if (cover != Cover.ROOF) { // under open sky, with or without an umbrella
            Rain.Visual v = r.rain.visual;
            if (v != null && v.particle != null) {
                Compat.spawn(p, v.particle, p.getLocation().add(0, 3.5, 0), v.count, v.radius / 2, 2.5, 0, v.color);
            }
            plugin.drops().rainOn(p, s, r);
        }
        if (cover == Cover.ITEM && r.rain.protection.wear > 0 && age - s.wornAt >= 20) {
            s.wornAt = age;
            EquipmentSlot slot = r.rain.protection.find(plugin, p);
            if (slot != null) {
                Protection.wear(p, slot, r.rain.protection.wear);
            }
        }
        if (cover == Cover.NONE) {
            if (!grace) {
                blocks(p, s, r, Trigger.ON_PLAYER_WET, age);
            }
            return;
        }
        if (before == Cover.NONE) { // took cover just now: every block runs once, then those with a period repeat
            for (Block b : r.rain.blocks(Trigger.ON_PLAYER_SHELTERED)) {
                s.ran.put(b, age);
            }
            plugin.dispatcher().fire(r, new RainContext(r, Trigger.ON_PLAYER_SHELTERED).player(p));
        } else {
            blocks(p, s, r, Trigger.ON_PLAYER_SHELTERED, age);
        }
    }

    private void blocks(Player p, State s, ActiveRain r, Trigger trigger, int age) {
        for (Block b : r.rain.blocks(trigger)) {
            if (r.ended()) { // stopped by the block before
                return;
            }
            Integer last = s.ran.get(b);
            if (last == null ? trigger == Trigger.ON_PLAYER_WET : b.every > 0 && age - last >= b.every) {
                // Keep the rhythm although pulses are coarser than ticks.
                s.ran.put(b, last == null || age - last >= 2 * b.every ? age : last + b.every);
                plugin.dispatcher().fire(r, new RainContext(r, trigger).player(p), Dispatcher.only(b));
            }
        }
    }

    private Cover cover(Player p, ActiveRain r) {
        return !openSky(p.getEyeLocation()) ? Cover.ROOF : r.rain.protection.find(plugin, p) != null ? Cover.ITEM : Cover.NONE;
    }

    /** Whether nothing solid or liquid is above this point. The chunk must be loaded and owned by this thread. */
    public static boolean openSky(Location at) {
        World w = at.getWorld();
        return w != null && w.getEnvironment() != World.Environment.NETHER
                && w.getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.MOTION_BLOCKING) < at.getBlockY();
    }

    // ------------------------------------------------------------------ what the player sees

    /** Weather only for this player, put back when he leaves the rain. Player's thread. */
    public void weather(Player p, WeatherType type) {
        State s = states.get(p.getUniqueId());
        if (s == null || !s.entered) {
            return;
        }
        if (!s.weatherTouched) {
            s.weatherTouched = true;
            s.oldWeather = p.getPlayerWeather();
        }
        s.weather = type;
        s.weatherWorld = p.getWorld();
        p.setPlayerWeather(type);
    }

    /** Fixed time of day only for this player, put back when he leaves the rain. Player's thread. */
    public void time(Player p, long time) {
        State s = states.get(p.getUniqueId());
        if (s == null || !s.entered) {
            return;
        }
        if (!s.timeTouched) {
            s.timeTouched = true;
            s.oldRelative = p.isPlayerTimeRelative();
            s.oldOffset = p.getPlayerTimeOffset();
        }
        p.setPlayerTime(time, false);
    }

    private static void restore(Player p, State s) {
        if (s.weatherTouched) {
            if (s.oldWeather == null) {
                p.resetPlayerWeather();
            } else {
                p.setPlayerWeather(s.oldWeather);
            }
        }
        if (s.timeTouched) {
            if (s.oldRelative && s.oldOffset == 0) {
                p.resetPlayerTime();
            } else {
                p.setPlayerTime(s.oldOffset, s.oldRelative);
            }
        }
        s.weatherTouched = false;
        s.timeTouched = false;
    }

    private void bar(Player p, State s, ActiveRain r) {
        if (!plugin.getConfig().getBoolean("bossbar", true) || s.refused) {
            return;
        }
        String title = Messages.format(p, plugin.messages().plain(r.running() ? "bossbar.running" : "bossbar.countdown"),
                "rain", r.name(), "time", Times.clock(r.secondsLeft()), "zone", r.zoneName());
        if (s.bar == null) {
            s.bar = Bukkit.createBossBar(title, r.rain.barColor, r.rain.barStyle);
            s.bar.addPlayer(p);
        } else if (title.equals(s.shown)) {
            return;
        }
        s.shown = title;
        s.bar.setTitle(title);
        s.bar.setProgress(r.running() ? Math.max(0D, Math.min(1D, 1D - r.age / (double) r.duration)) : 1D);
    }

    private static void clearBar(State s) {
        if (s.bar != null) {
            s.bar.removeAll();
            s.bar = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        State s = states.get(e.getPlayer().getUniqueId());
        if (s != null) {
            leave(e.getPlayer(), s);
        }
    }

    /** Players who still have something to be put back. */
    List<Player> touched() {
        List<Player> out = new java.util.ArrayList<>();
        for (UUID id : states.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }
}
