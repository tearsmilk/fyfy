package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** The traps and the escape item on the crafting table: by default three iron (or gold) ingots in a column, and two iron and one gold ingot. */
public final class TrapRecipe {

    /** The recipe of the first version. */
    private static final NamespacedKey OLD = new NamespacedKey("systematic", "trap");
    public static final NamespacedKey ESCAPE = new NamespacedKey("systematic", "livalka");
    private static final List<NamespacedKey> INSTALLED = new ArrayList<>();

    private TrapRecipe() {}

    public static NamespacedKey key(TrapType t) {
        return new NamespacedKey("systematic", "trap_" + t.id());
    }

    /** The recipes that are in the game now. */
    public static List<NamespacedKey> installed() {
        return List.copyOf(INSTALLED);
    }

    /** Put in as the settings say now; the ones from before are taken out first. */
    public static void install(TrapMechanic traps, Logger log) {
        boolean changed = false;
        List<NamespacedKey> before = new ArrayList<>(INSTALLED);
        before.add(OLD);
        for (NamespacedKey k : before) {
            if (Bukkit.getRecipe(k) != null) {
                Bukkit.removeRecipe(k, false);
                changed = true;
            }
        }
        INSTALLED.clear();
        Settings s = traps.settings();
        for (TrapType t : s.types()) {
            if (!t.recipe()) {
                continue;
            }
            ShapedRecipe r = new ShapedRecipe(key(t), traps.item().create(t, t.recipeAmount()));
            r.shape(t.rows().toArray(new String[0]));
            for (Map.Entry<Character, Material> e : t.ingredients().entrySet()) {
                r.setIngredient(e.getKey(), e.getValue());
            }
            changed |= add(r, key(t), log, "types." + t.id());
        }
        Settings.Escape e = s.escape();
        if (e.recipe()) {
            ShapelessRecipe r = new ShapelessRecipe(ESCAPE, traps.item().createEscape(e.amount()));
            for (Material m : e.ingredients()) {
                r.addIngredient(m);
            }
            changed |= add(r, ESCAPE, log, "livalka");
        }
        if (changed) {
            Bukkit.updateRecipes();
        }
    }

    private static boolean add(org.bukkit.inventory.Recipe r, NamespacedKey key, Logger log, String where) {
        if (Bukkit.addRecipe(r, false)) {
            INSTALLED.add(key);
            return true;
        }
        log.warning("traps/config.yml, " + where + ": the recipe could not be added");
        return false;
    }
}
