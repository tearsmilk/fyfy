package me.tearsmilk.buyerfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Pebbles of the plugin Systematic, a currency you can hold, by reflection: nothing of it is needed to build or run.
 * Everything with a player only on the main thread, as Systematic wants it.
 */
public final class Pebbles {

    /** How the goods write it in items.yml: item: systematic:pebble */
    public static final String REF = "systematic:pebble";
    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.systematic" + ".api.";

    private static final class Api {
        final Plugin plugin;
        final Method pebbles;
        final Method ready;
        final Method is;
        final Method icon;
        final Method count;
        final Method take;
        final Method give;
        final Method send;
        final Method hold;
        final Method confirm;
        final Method release;
        final Method confirmed;

        Api(Plugin plugin) throws ReflectiveOperationException {
            this.plugin = plugin;
            ClassLoader loader = plugin.getClass().getClassLoader();
            pebbles = Class.forName(API + "Systematic", true, loader).getMethod("pebbles");
            Class<?> type = Class.forName(API + "Pebbles", true, loader); // the methods of the interface, not of the object
            ready = type.getMethod("isReady");
            is = type.getMethod("isPebble", ItemStack.class);
            icon = type.getMethod("icon", int.class); // looks like one, is none: for menus
            count = type.getMethod("count", Player.class);
            take = type.getMethod("take", Player.class, int.class, String.class);
            give = type.getMethod("give", Player.class, int.class, String.class);
            send = type.getMethod("send", UUID.class, String.class, int.class, String.class);
            hold = type.getMethod("hold", Player.class, int.class, String.class);
            confirm = type.getMethod("confirm", long.class);
            release = type.getMethod("release", long.class);
            Method c;
            try {
                c = type.getMethod("wasConfirmed", long.class);
            } catch (NoSuchMethodException e) {
                c = null; // an older Systematic
            }
            confirmed = c;
        }
    }

    private static volatile Api api;

    private Pebbles() {}

    /** Null while Systematic is not here. */
    private static Api api() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Systematic");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Api a = api;
        if (a == null || a.plugin != p) {
            try {
                a = new Api(p);
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
            api = a;
        }
        return a;
    }

    private static Object call(Method m, Object... args) throws ReflectiveOperationException {
        Api a = api();
        if (a == null) {
            throw new ClassNotFoundException("Systematic");
        }
        return m.invoke(a.pebbles.invoke(null), args);
    }

    /** Whether pebbles can be given and taken now. */
    public static boolean ready() {
        Api a = api();
        try {
            return a != null && (Boolean) call(a.ready);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Any thread. */
    public static boolean is(ItemStack item) {
        Api a = item == null ? null : api();
        try {
            return a != null && (Boolean) call(a.is, item);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The picture of a pebble for menus, not a real one; null when Systematic is not here. */
    public static ItemStack icon() {
        Api a = api();
        try {
            return a == null ? null : (ItemStack) call(a.icon, 1);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** In his inventory; -1 when it cannot be asked (not here, not the main thread). */
    public static int count(Player p) {
        Api a = api();
        if (a == null || !Bukkit.isPrimaryThread()) {
            return -1;
        }
        try {
            return (Integer) call(a.count, p);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    /** All or nothing, main thread. */
    public static boolean take(Player p, int amount, String reason) {
        Api a = api();
        try {
            return a != null && Bukkit.isPrimaryThread() && amount > 0 && (Boolean) call(a.take, p, amount, reason);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Into his inventory, else Systematic delivers them to him by itself a little later. All or nothing. */
    public static boolean give(UUID id, String name, int amount, String reason) {
        Api a = api();
        if (a == null || amount <= 0) {
            return false;
        }
        try {
            Player p = Bukkit.getPlayer(id);
            if (p != null && Bukkit.isPrimaryThread() && (Boolean) call(a.give, p, amount, reason)) {
                return true;
            }
            return (Boolean) call(a.send, id, name, amount, reason);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Takes them for a purchase in two steps; 0 = he has fewer or it is not possible. Main thread. If the server dies before confirm, he gets them back. */
    public static long hold(Player p, int amount, String reason) {
        Api a = api();
        try {
            return a == null || !Bukkit.isPrimaryThread() || amount <= 0 ? 0 : (Long) call(a.hold, p, amount, reason);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /** He has what he paid for. */
    public static boolean confirm(long hold) {
        Api a = api();
        try {
            return a != null && hold != 0 && (Boolean) call(a.confirm, hold);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** He gets them back. */
    public static boolean release(long hold) {
        Api a = api();
        try {
            return a != null && hold != 0 && (Boolean) call(a.release, hold);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Whether this hold was confirmed (paid); false also when it was released or Systematic cannot say. */
    public static boolean wasConfirmed(long hold) {
        Api a = api();
        try {
            return a != null && a.confirmed != null && hold != 0 && (Boolean) call(a.confirmed, hold);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** How many he carries, -1 = unknown. */
    public static int carried(Player p) {
        return count(p);
    }
}
