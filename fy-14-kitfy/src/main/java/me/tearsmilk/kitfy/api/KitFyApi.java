package me.tearsmilk.kitfy.api;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.kit.Kit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/** For other plugins. Everything may be called from any thread unless it says otherwise. */
public final class KitFyApi {

    private KitFyApi() {}

    private static KitFyPlugin plugin() {
        return JavaPlugin.getPlugin(KitFyPlugin.class);
    }

    /** Names of all kits. */
    public static List<String> kits() {
        List<String> out = new ArrayList<>();
        plugin().kits().all().forEach(k -> out.add(k.id));
        return out;
    }

    /** As if he had used /kit NAME. On the thread of the player. @return whether he got it */
    public static boolean claim(Player player, String kit) {
        return plugin().claims().claim(player, plugin().kits().get(kit), "kit");
    }

    /** Without permission, price and cooldown. He gets a bundle. Somebody who is away finds it in his box. @return false when there is no such kit */
    public static boolean give(OfflinePlayer player, String kit) {
        Kit k = plugin().kits().get(kit);
        return k != null && k.version != null && plugin().claims().bundles(player.getUniqueId(), String.valueOf(player.getName()), k.id, 1).startsWith("admin.given");
    }

    /** Every bundle has its own id and does not stack. @return false when there is no such kit */
    public static boolean giveBundles(OfflinePlayer player, String kit, int amount) {
        Kit k = plugin().kits().get(kit);
        return k != null && amount > 0 && plugin().claims().bundles(player.getUniqueId(), String.valueOf(player.getName()), k.id, amount).startsWith("admin.given");
    }

    /** Milliseconds until he may have the kit again; 0 = now, -1 = never. */
    public static long wait(OfflinePlayer player, String kit) {
        Kit k = plugin().kits().get(kit);
        me.tearsmilk.kitfy.core.Desk.Answer a = k == null ? null : plugin().desk().look(player.getUniqueId(), k.rules, Clock.now());
        return a == null || a.no != null && a.wait == 0 ? -1 : a.wait;
    }
}
