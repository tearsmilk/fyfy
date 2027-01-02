package me.tearsmilk.rainfy.api;

import me.tearsmilk.rainfy.hook.Hooks;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.Map;

/** Everything known about one moment of a rain. Not shared between players: each gets a copy. */
public final class RainContext {

    private final RunningRain rain;
    private final Trigger trigger;
    private final Map<String, String> vars = new LinkedHashMap<>();
    private Player player;
    private Entity entity;
    private RainDrop drop;
    private Location location;
    private double value;

    public RainContext(RunningRain rain, Trigger trigger) {
        this.rain = rain;
        this.trigger = trigger;
    }

    public RainContext player(Player player) {
        this.player = player;
        return this;
    }

    public RainContext entity(Entity entity) {
        this.entity = entity;
        return this;
    }

    public RainContext drop(RainDrop drop) {
        this.drop = drop;
        this.entity = drop.entity();
        this.value = drop.value();
        return this;
    }

    public RainContext at(Location location) {
        this.location = location;
        return this;
    }

    public RainContext value(double value) {
        this.value = value;
        return this;
    }

    /** A {key} for texts and commands. */
    public RainContext var(String key, Object value) {
        vars.put(key, String.valueOf(value));
        return this;
    }

    /** The same moment for another player, at that player's place. */
    public RainContext copyFor(Player other) {
        RainContext c = new RainContext(rain, trigger);
        c.vars.putAll(vars);
        c.entity = entity;
        c.drop = drop;
        c.value = value;
        c.player = other;
        return c;
    }

    public RunningRain rain() {
        return rain;
    }

    public Trigger trigger() {
        return trigger;
    }

    /** May be null. */
    public Player player() {
        return player;
    }

    /** The drop, the killed mob, the victim... May be null. */
    public Entity entity() {
        return entity;
    }

    /** May be null. */
    public RainDrop drop() {
        return drop;
    }

    /** Whether the place was set directly and is not just the player's position. */
    public boolean placed() {
        return location != null;
    }

    /** The place of the moment, otherwise the player's position, otherwise null. */
    public Location location() {
        return location != null ? location.clone() : player == null ? null : player.getLocation();
    }

    public double value() {
        return value;
    }

    public Map<String, String> vars() {
        return vars;
    }

    /** Fill {placeholders} and PlaceholderAPI. Colours are not applied. */
    public String fill(String text) {
        if (text.indexOf('{') >= 0) {
            for (Map.Entry<String, String> e : vars.entrySet()) {
                text = text.replace("{" + e.getKey() + "}", e.getValue());
            }
            text = text.replace("{rain}", rain.name()).replace("{rain_id}", rain.id()).replace("{zone}", rain.zoneName())
                    .replace("{value}", Ranges.show(value)).replace("{drop}", drop == null ? "" : drop.type())
                    .replace("{time_left}", Times.clock(rain.secondsLeft())).replace("{seconds_left}", String.valueOf(rain.secondsLeft()))
                    .replace("{buyer}", rain.buyer() == null ? "" : rain.buyer());
            if (text.contains("{players}")) {
                text = text.replace("{players}", String.valueOf(rain.players().size()));
            }
            if (player != null) {
                text = text.replace("{player}", player.getName()).replace("{score}", String.valueOf(rain.score(player.getUniqueId())));
            }
            Location at = text.contains("{x}") || text.contains("{y}") || text.contains("{z}") || text.contains("{world}") ? location() : null;
            if (at != null && at.getWorld() != null) {
                text = text.replace("{x}", String.valueOf(at.getBlockX())).replace("{y}", String.valueOf(at.getBlockY()))
                        .replace("{z}", String.valueOf(at.getBlockZ())).replace("{world}", at.getWorld().getName());
            }
        }
        return Hooks.placeholders(player, text);
    }
}
