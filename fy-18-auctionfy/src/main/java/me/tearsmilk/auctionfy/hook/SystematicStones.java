package me.tearsmilk.auctionfy.hook;

import me.tearsmilk.auctionfy.core.Stones;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/** The physical currency of Systematic, by reflection. Its things go from the player into its store "auction" and out of it, never through our hands. */
public final class SystematicStones implements Stones {

    private static final String STORE = "auction";
    private static final String API = "me.tearsmilk.systematic" + ".api.";
    private final Logger logger;
    private boolean told;

    public SystematicStones(Logger logger) {
        this.logger = logger;
    }

    /** Null when it is not here or too old. */
    private Object ask(String method, Class<?>[] types, Object... args) {
        Plugin p = Bukkit.getPluginManager().getPlugin("Systematic");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        try {
            ClassLoader loader = p.getClass().getClassLoader();
            Object pebbles = Class.forName(API + "Systematic", true, loader).getMethod("pebbles").invoke(null);
            Method m = Class.forName(API + "Pebbles", true, loader).getMethod(method, types);
            return m.invoke(pebbles, args);
        } catch (ReflectiveOperationException | LinkageError e) {
            if (!told) {
                told = true;
                logger.warning("This Systematic is too old for the auction, its currency cannot be sold: " + e);
            }
            return null;
        }
    }

    private boolean yes(String method, Class<?>[] types, Object... args) {
        return Boolean.TRUE.equals(ask(method, types, args));
    }

    @Override
    public boolean ready() {
        return yes("isReady", new Class<?>[0]) && ask("stored", new Class<?>[] {String.class}, STORE) != null;
    }

    public boolean is(ItemStack item) {
        return yes("isPebble", new Class<?>[] {ItemStack.class}, item);
    }

    /** Whether it is a title on a tag: always one piece, and time means nothing to it. */
    public boolean isTitle(ItemStack item) {
        return Boolean.TRUE.equals(title("isTitleTag", item));
    }

    /** Which title it is; null when it is none. */
    public String titleId(ItemStack item) {
        return isTitle(item) ? (String) title("tagTitleId", item) : null;
    }

    /** This tag is his now. @return false when it is worth nothing any more; true as well when that cannot be asked */
    public boolean transfer(ItemStack tag, UUID who, String name) {
        if (!isTitle(tag)) {
            return true;
        }
        try {
            ClassLoader loader = Bukkit.getPluginManager().getPlugin("Systematic").getClass().getClassLoader();
            Object titles = Class.forName(API + "Systematic", true, loader).getMethod("titles").invoke(null);
            return !Boolean.FALSE.equals(Class.forName(API + "Titles", true, loader).getMethod("transfer", ItemStack.class, UUID.class, String.class, String.class).invoke(titles, tag, who, name, "auction"));
        } catch (ReflectiveOperationException | LinkageError e) {
            return true; // an older one does not write it down
        }
    }

    private static Object title(String method, ItemStack item) {
        Plugin p = item == null || item.getType() != org.bukkit.Material.NAME_TAG ? null : Bukkit.getPluginManager().getPlugin("Systematic");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        try {
            ClassLoader loader = p.getClass().getClassLoader();
            Object titles = Class.forName(API + "Systematic", true, loader).getMethod("titles").invoke(null);
            return Class.forName(API + "Titles", true, loader).getMethod(method, ItemStack.class).invoke(titles, item);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null; // an older one has no titles
        }
    }

    /** Looks like it and is none; null without Systematic. */
    public ItemStack icon(int amount) {
        return (ItemStack) ask("icon", new Class<?>[] {int.class}, amount);
    }

    @Override
    public int room(UUID who) {
        Player p = Bukkit.getPlayer(who);
        Object n = p == null ? null : ask("room", new Class<?>[] {Player.class}, p);
        return n == null ? 0 : (Integer) n;
    }

    @Override
    public long hold(UUID who, int amount) {
        Player p = Bukkit.getPlayer(who);
        Object n = p == null ? null : ask("hold", new Class<?>[] {Player.class, int.class, String.class}, p, amount, "auction");
        return n == null ? 0 : (Long) n;
    }

    @Override
    public void release(long hold) {
        ask("release", new Class<?>[] {long.class}, hold);
    }

    @Override
    public boolean store(long hold) {
        return yes("store", new Class<?>[] {long.class, String.class}, hold, STORE);
    }

    @Override
    public boolean confirmed(long hold) {
        return yes("wasConfirmed", new Class<?>[] {long.class}, hold);
    }

    @Override
    public boolean deliver(String key, UUID who, String name, int amount) {
        return yes("deliver", new Class<?>[] {String.class, UUID.class, String.class, int.class, String.class, String.class}, key, who, name, amount, STORE, "auction");
    }

    @Override
    public boolean discard(String key, int amount) {
        return yes("discard", new Class<?>[] {String.class, int.class, String.class, String.class}, key, amount, STORE, "nobody fetched them");
    }
}
