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

    /** The UUID this player had before the last change (see {@link PlayerIdentityMoveEvent}), or null. For data that still lies under it. */
    public static UUID previous(UUID current) {
        return plugin().identities().previous(current);
    }

    /** The UUID the owner of this one has now: the same one when he never got another. */
    public static UUID current(UUID any) {
        return plugin().identities().current(any);
    }

    /** The spawn of the server, a copy. */
    public static Location spawn() {
        return plugin().spawn();
    }

    /** Sends a player away with the waiting time and the checks the owner has set up. On the thread of the player. @param arrived may be null */
    public static void teleport(Player player, Location to, Runnable arrived) {
        plugin().travel().go(player, to, arrived);
    }

    /**
     * Makes /back lead to this place. Call it after your own teleport has worked, with the place from before it.
     * On Paper and Spigot long teleports of other plugins are noticed without this, Folia does not tell about them.
     * Nothing happens before the player has logged in or when the base module is off.
     */
    public static void rememberBack(Player player, Location from) {
        plugin().travel().remember(player, from);
    }

    /** The second currency. Never null; while its module is off nobody has anything. Changes: {@link RubiesChangeEvent}. */
    public static RubiesApi rubies() {
        return plugin().rubies();
    }

    /** The money of the server, the same as /balance. Never null; {@link MoneyApi#available()} says whether it works. */
    public static MoneyApi money() {
        return MONEY;
    }

    private static final MoneyApi MONEY = new MoneyApi() {
        private me.tearsmilk.startyfy.economy.Economy economy() {
            me.tearsmilk.startyfy.economy.Economy e = plugin().economy().resolve(null);
            return e == null || !e.available() ? null : e;
        }

        @Override
        public boolean available() {
            return economy() != null;
        }

        @Override
        public double balance(UUID player) {
            me.tearsmilk.startyfy.economy.Economy e = economy();
            return e == null ? Double.NaN : e.balance(org.bukkit.Bukkit.getOfflinePlayer(player));
        }

        @Override
        public boolean take(UUID player, double amount, String reason) {
            me.tearsmilk.startyfy.economy.Economy e = economy();
            return e != null && amount >= 0 && !Double.isNaN(amount) && !Double.isInfinite(amount) && e.withdraw(org.bukkit.Bukkit.getOfflinePlayer(player), amount);
        }

        @Override
        public boolean give(UUID player, double amount, String reason) {
            me.tearsmilk.startyfy.economy.Economy e = economy();
            return e != null && amount >= 0 && !Double.isNaN(amount) && !Double.isInfinite(amount) && e.deposit(org.bukkit.Bukkit.getOfflinePlayer(player), amount);
        }

        @Override
        public boolean whole() {
            me.tearsmilk.startyfy.economy.Economy e = economy();
            return e != null && e.whole();
        }
    };

    /** {value, signature} of the skin of a licence name; null inside when there is none. */
    public static CompletableFuture<String[]> skin(String licenceName) {
        return plugin().skins().find(licenceName).thenApply(StartyApi::pair);
    }

    private static String[] pair(Skin s) {
        return s == null ? null : new String[] {s.value, s.signature};
    }
}
