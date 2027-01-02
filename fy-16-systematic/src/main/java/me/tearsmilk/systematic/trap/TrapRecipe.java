package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ShapedRecipe;

import java.util.Map;
import java.util.logging.Logger;

/** The trap on the crafting table: by default three iron ingots in a column, any column. */
public final class TrapRecipe {

    public static final NamespacedKey KEY = new NamespacedKey("systematic", "trap");

    private TrapRecipe() {}

    /** Put in as the settings say now, or taken out. */
    public static void install(TrapMechanic traps, Logger log) {
        Settings s = traps.settings();
        boolean had = Bukkit.getRecipe(KEY) != null;
        if (had) {
            Bukkit.removeRecipe(KEY, false);
        }
        if (!s.recipe()) {
            if (had) {
                Bukkit.updateRecipes();
            }
            return;
        }
        ShapedRecipe r = new ShapedRecipe(KEY, traps.item().create(s.recipeAmount()));
        r.shape(s.rows().toArray(new String[0]));
        for (Map.Entry<Character, org.bukkit.Material> e : s.ingredients().entrySet()) {
            r.setIngredient(e.getKey(), e.getValue());
        }
        if (!Bukkit.addRecipe(r, true)) {
            log.warning("traps/config.yml: the recipe of the trap could not be added");
        }
    }
}
