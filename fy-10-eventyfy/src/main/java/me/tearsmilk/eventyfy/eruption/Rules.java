package me.tearsmilk.eventyfy.eruption;

import me.tearsmilk.eventyfy.event.Place;
import org.bukkit.configuration.ConfigurationSection;

/** Settings of config.yml that hold for all kinds, as they were when the eruption was prepared. */
final class Rules {

    final int hotTicks;
    final int lifeTicks;
    final double pickupRadius;
    final boolean glow;
    final boolean names;
    final double lootFactor;
    final double dangerFactor;

    final boolean heart;
    final boolean hold;
    final int holdTicks;
    final double holdRadius;
    /** Distance from the middle at which a carrier has won. */
    final double carryTo;
    final int heartHotTicks;
    final int heartAgainTicks;
    final boolean heartGlow;
    final int heartSlow;

    Rules(ConfigurationSection config, Place place, boolean hot) {
        hotTicks = hot ? ticks(config, "loot.hot-seconds") : 0;
        lifeTicks = Math.max(20, ticks(config, "loot.life-seconds"));
        pickupRadius = Math.max(0.5, Math.min(4, config.getDouble("loot.pickup-radius")));
        glow = config.getBoolean("loot.glow");
        names = config.getBoolean("loot.names");
        lootFactor = Math.max(0, config.getDouble("loot.amount-factor"));
        dangerFactor = Math.max(0, config.getDouble("loot.danger-factor"));
        heart = config.getBoolean("heart.enabled");
        hold = "hold".equalsIgnoreCase(config.getString("heart.mode"));
        holdTicks = Math.max(20, ticks(config, "heart.hold-seconds"));
        holdRadius = Math.max(1, config.getDouble("heart.hold-radius"));
        carryTo = Math.min(place.reach - 1.5, place.radius + Math.max(0, config.getDouble("heart.carry-blocks")));
        heartHotTicks = ticks(config, "heart.hot-seconds");
        heartAgainTicks = ticks(config, "heart.dropped-hot-seconds");
        heartGlow = config.getBoolean("heart.glow");
        heartSlow = Math.max(0, Math.min(5, config.getInt("heart.slowness")));
    }

    private static int ticks(ConfigurationSection config, String key) {
        return (int) Math.max(0, Math.min(72000, Math.round(config.getDouble(key) * 20)));
    }
}
