package me.tearsmilk.relogfy.util;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Items of the Systematic plugin, reached by reflection: it is not needed and may come or go.
 * Title tags never fall to the ground, not even from a body. Pebbles (Штуковины) fall when he quits, by Systematic itself.
 */
public final class Systematic {

    private static final String API = "me.tearsmilk.systematic.api.Systematic";

    /** The plugin object the methods belong to: they are looked up again when it is another one (a reload). */
    private static Object loadedBy;
    private static Method titles;
    private static Method isTitleTag;
    private static Method pebbles;
    private static Method isPebble;

    private Systematic() {}

    public static boolean isTitleTag(ItemStack item) {
        return ask(item, true);
    }

    public static boolean isPebble(ItemStack item) {
        return ask(item, false);
    }

    private static synchronized boolean ask(ItemStack item, boolean tag) {
        if (item == null) {
            return false;
        }
        Plugin p = Bukkit.getPluginManager().getPlugin("Systematic");
        if (p == null || !p.isEnabled()) {
            return false;
        }
        try {
            if (loadedBy != p) {
                Class<?> api = p.getClass().getClassLoader().loadClass(API);
                titles = api.getMethod("titles");
                pebbles = api.getMethod("pebbles");
                isTitleTag = titles.getReturnType().getMethod("isTitleTag", ItemStack.class);
                isPebble = pebbles.getReturnType().getMethod("isPebble", ItemStack.class);
                loadedBy = p;
            }
            Object part = (tag ? titles : pebbles).invoke(null);
            return part != null && Boolean.TRUE.equals((tag ? isTitleTag : isPebble).invoke(part, item));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            loadedBy = null; // an older Systematic without titles: nothing is a tag
            return false;
        }
    }

    /** The slots that are emptied when he loses his items: all but those that stay. */
    public static <T> List<Integer> lost(T[] contents, Predicate<T> stays) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] != null && !stays.test(contents[i])) {
                out.add(i);
            }
        }
        return out;
    }

    /** What a body drops: none of the tags, and the pebbles only when they are still in his inventory. */
    public static <T> List<T> drops(List<T> copied, Predicate<T> tag, Predicate<T> pebble, List<T> pebblesLeft) {
        List<T> out = new ArrayList<>();
        for (T item : copied) {
            if (!tag.test(item) && !pebble.test(item)) {
                out.add(item);
            }
        }
        out.addAll(pebblesLeft);
        return out;
    }
}
