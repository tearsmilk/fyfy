package me.tearsmilk.bowfy.api;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Entry point for other plugins. Get it with {@link #get()} after BowFy is enabled. */
public final class BowFyApi {

    private static volatile BowFyApi instance;
    private final BowFyPlugin plugin;

    public BowFyApi(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @return the API, or null while BowFy is not enabled */
    public static BowFyApi get() {
        return instance;
    }

    /** Called by BowFy itself. */
    public static void set(BowFyApi api) {
        instance = api;
    }

    /** Adds an action type; a name that exists is replaced. Do it in onEnable. */
    public void registerAction(String type, BowAction action) {
        plugin.effects().register(type, action);
    }

    /** Adds a flight type for projectile.flight. */
    public void registerFlight(String type, FlightModifier modifier) {
        plugin.effects().registerFlight(type, modifier);
    }

    public List<String> bowIds() {
        List<String> out = new ArrayList<>();
        for (BowType t : plugin.bows().all()) {
            out.add(t.id);
        }
        return out;
    }

    public List<String> modeIds() {
        List<String> out = new ArrayList<>();
        for (Mode m : plugin.modes().all()) {
            out.add(m.id);
        }
        return out;
    }

    /** @return a new bow, or null for an unknown id; mode may be null */
    public ItemStack createBow(String bow, String mode) {
        BowType t = plugin.bows().get(bow);
        return t == null ? null : plugin.items().create(t, plugin.modes().get(mode));
    }

    /** @return the bow id of this item, or null when it is not a BowFy bow */
    public String bowId(ItemStack item) {
        BowState s = plugin.items().read(item);
        return s == null ? null : s.type.id;
    }

    public String modeId(ItemStack item) {
        BowState s = plugin.items().read(item);
        return s == null ? null : s.mode;
    }

    /** Modes stored in this item. */
    public List<String> modesOf(ItemStack item) {
        BowState s = plugin.items().read(item);
        return s == null ? Collections.emptyList() : new ArrayList<>(s.modes);
    }

    /** @return a copy of the bow with one more mode, or null when that is not possible */
    public ItemStack unlock(ItemStack item, String mode) {
        BowState s = plugin.items().read(item);
        Mode m = plugin.modes().get(mode);
        if (s == null || m == null || !s.type.allows(m.id)) {
            return null;
        }
        s.modes.add(m.id);
        return plugin.items().write(item, s);
    }

    /**
     * Fires a mode from the player's eyes without a bow, cooldown or cost.
     * Must run on the thread that owns the player.
     *
     * @param draw 0..1
     * @return false for an unknown mode or when BowShootEvent was cancelled
     */
    public boolean shoot(Player player, String mode, double draw) {
        Mode m = plugin.modes().get(mode);
        return m != null && plugin.shooter().free(player, m, draw);
    }
}
