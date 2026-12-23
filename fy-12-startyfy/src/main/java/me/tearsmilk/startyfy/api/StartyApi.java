package me.tearsmilk.startyfy.api;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** What other plugins may ask. All methods may be called from any thread unless they say otherwise. */
public final class StartyApi {

    private StartyApi() {}

    private static StartyFyPlugin plugin() {
        return JavaPlugin.getPlugin(StartyFyPlugin.class);
    }

    /** Whether the player has proved who he is (always true when the login module is off). */
    public static boolean isLoggedIn(Player player) {
        return plugin().logins().passed(player);
    }

    /** The licence this name is bound to with /premium link, or null. */
    public static UUID licenceOf(String name) {
        return plugin().licences().licence(name);
    }

    /** The spawn of the server, a copy. */
    public static Location spawn() {
        return plugin().spawn();
    }

    /** Sends a player away with the waiting time and the checks the owner has set up. On the thread of the player. @param arrived may be null */
    public static void teleport(Player player, Location to, Runnable arrived) {
        plugin().travel().go(player, to, arrived);
    }

    /** {value, signature} of the skin of a licence name; null inside when there is none. */
    public static CompletableFuture<String[]> skin(String licenceName) {
        return plugin().skins().find(licenceName).thenApply(StartyApi::pair);
    }

    private static String[] pair(Skin s) {
        return s == null ? null : new String[] {s.value, s.signature};
    }
}
