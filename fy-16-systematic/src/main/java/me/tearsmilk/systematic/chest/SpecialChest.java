package me.tearsmilk.systematic.chest;

import me.tearsmilk.systematic.pebble.Pebble;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.UUID;

/** The only chest that takes pebbles. An item with a mark inside; the block keeps the mark and who has placed it. */
public final class SpecialChest {

    public static final NamespacedKey RECIPE = new NamespacedKey("systematic", "pebble-chest");
    private static final Material BLOCK = Material.OXIDIZED_COPPER_CHEST;
    private static final NamespacedKey MARK = new NamespacedKey("systematic", "pebble-chest");
    private static final NamespacedKey OWNER = new NamespacedKey("systematic", "pebble-chest-owner");
    private static final NamespacedKey NAME = new NamespacedKey("systematic", "pebble-chest-name");

    private volatile ItemStack real;
    private volatile ItemStack picture;

    /** @param pebble as it looks now: the recipe wants real ones */
    public void look(String name, List<String> lore, ItemStack pebble) {
        ItemStack item = new ItemStack(BLOCK);
        item.editMeta(meta -> {
            meta.displayName(Pebble.text(name));
            meta.lore(lore.stream().map(Pebble::text).toList());
        });
        picture = item;
        ItemStack marked = item.clone();
        marked.editPersistentDataContainer(data -> data.set(MARK, PersistentDataType.BYTE, (byte) 1));
        real = marked;
        Bukkit.removeRecipe(RECIPE);
        ShapedRecipe recipe = new ShapedRecipe(RECIPE, create());
        recipe.shape(" p ", "pcp", " p ");
        recipe.setIngredient('p', new RecipeChoice.ExactChoice(pebble));
        recipe.setIngredient('c', new RecipeChoice.MaterialChoice(Material.CHEST));
        Bukkit.addRecipe(recipe, true);
    }

    public ItemStack create() {
        return real.clone();
    }

    /** The same look without the mark, for menus. */
    public ItemStack icon() {
        return picture.clone();
    }

    public static boolean is(ItemStack item) {
        return item != null && item.getType() == BLOCK && item.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    /** The present look. @return the same item when it is as it should be */
    public ItemStack fresh(ItemStack item) {
        return !is(item) || item.isSimilar(real) ? item : real.asQuantity(item.getAmount());
    }

    /** @param state may be any block, also one that somebody has scraped */
    public static boolean is(BlockState state) {
        return state instanceof Chest c && c.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    static void mark(Chest chest, Player owner) {
        PersistentDataContainer data = chest.getPersistentDataContainer();
        data.set(MARK, PersistentDataType.BYTE, (byte) 1);
        data.set(OWNER, PersistentDataType.STRING, owner.getUniqueId().toString());
        data.set(NAME, PersistentDataType.STRING, owner.getName());
    }

    /** What the block itself says. */
    static ChestBook.Entry entry(Chest chest, int count) {
        PersistentDataContainer data = chest.getPersistentDataContainer();
        return new ChestBook.Entry(UUID.fromString(data.getOrDefault(OWNER, PersistentDataType.STRING, "00000000-0000-0000-0000-000000000000")),
                data.getOrDefault(NAME, PersistentDataType.STRING, "?"), count);
    }
}
