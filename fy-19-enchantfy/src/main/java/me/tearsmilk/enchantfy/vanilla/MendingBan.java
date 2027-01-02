package me.tearsmilk.enchantfy.vanilla;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.keys.tags.EnchantmentTagKeys;
import io.papermc.paper.registry.tag.TagKey;
import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.item.Gear;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PiglinBarterEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Mending of the game is taken out of everything the game gives: the enchanting table, villagers (also the ones that
 * are there already, when their trades are opened), loot of chests and mobs, vaults, fishing, bartering, what mobs drop.
 * Only our Mending (marked by Gear.MENDING) stays.
 */
public final class MendingBan implements Listener {

    private final EnchantFyPlugin plugin;

    public MendingBan(EnchantFyPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean on(String what) {
        return plugin.getConfig().getBoolean("mending-removal." + what, true);
    }

    /**
     * Takes Mending of the game off one thing. A book that had nothing else gets other enchantments from the tag.
     *
     * @return the same stack (changed in place) or a replacement; null stays null
     */
    public ItemStack clean(ItemStack item, TagKey<Enchantment> instead) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || Gear.ownMending(item) || plugin.books().isOurs(item)) {
            return item;
        }
        if (item.getItemMeta() instanceof EnchantmentStorageMeta s) {
            if (!s.hasStoredEnchant(Enchantment.MENDING)) {
                return item;
            }
            s.removeStoredEnchant(Enchantment.MENDING);
            if (!s.hasStoredEnchants()) {
                if (!on("replace-books")) {
                    return new ItemStack(Material.BOOK, item.getAmount());
                }
                Enchantment other = random(instead);
                if (other == null) {
                    return new ItemStack(Material.BOOK, item.getAmount());
                }
                s.addStoredEnchant(other, 1 + ThreadLocalRandom.current().nextInt(Math.max(1, other.getMaxLevel())), false);
            }
            item.setItemMeta(s);
            return item;
        }
        if (item.getEnchantmentLevel(Enchantment.MENDING) > 0) {
            item.removeEnchantment(Enchantment.MENDING);
        }
        return item;
    }

    private static Enchantment random(TagKey<Enchantment> tag) {
        List<Enchantment> all = new ArrayList<>(RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).getTagValues(tag));
        all.remove(Enchantment.MENDING);
        return all.isEmpty() ? null : all.get(ThreadLocalRandom.current().nextInt(all.size()));
    }

    /** The whole list in place. @return whether anything changed */
    boolean cleanAll(List<ItemStack> items, TagKey<Enchantment> instead) {
        boolean changed = false;
        for (int i = 0; i < items.size(); i++) {
            ItemStack before = items.get(i);
            ItemStack was = before == null ? null : before.clone();
            ItemStack now = clean(before, instead);
            if (now != before || was != null && !was.equals(now)) {
                items.set(i, now);
                changed = true;
            }
        }
        return changed;
    }

    // ---------------------------------------------------------------- the enchanting table

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOffers(PrepareItemEnchantEvent e) {
        if (!on("enchanting-table")) {
            return;
        }
        for (EnchantmentOffer o : e.getOffers()) {
            if (o != null && o.getEnchantment().equals(Enchantment.MENDING)) {
                o.setEnchantment(Enchantment.UNBREAKING);
                o.setEnchantmentLevel(Math.min(3, Math.max(1, o.getEnchantmentLevel())));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) {
        if (on("enchanting-table")) {
            e.getEnchantsToAdd().remove(Enchantment.MENDING);
        }
    }

    // ---------------------------------------------------------------- villagers

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrade(VillagerAcquireTradeEvent e) {
        if (on("villagers")) {
            MerchantRecipe r = cleanRecipe(e.getRecipe());
            if (r != null) {
                e.setRecipe(r);
            }
        }
    }

    /** Villagers that had Mending before this plugin came. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (!on("villagers") || !(e.getInventory() instanceof MerchantInventory inv)) {
            return;
        }
        Merchant m = inv.getMerchant();
        for (int i = 0; i < m.getRecipeCount(); i++) {
            MerchantRecipe r = cleanRecipe(m.getRecipe(i));
            if (r != null) {
                m.setRecipe(i, r);
            }
        }
    }

    /** @return a new recipe, or null when it had no Mending */
    MerchantRecipe cleanRecipe(MerchantRecipe r) {
        ItemStack before = r.getResult();
        if (Gear.ownMending(before) || !hasMending(before)) {
            return null;
        }
        ItemStack now = clean(before.clone(), EnchantmentTagKeys.TRADEABLE);
        MerchantRecipe out = new MerchantRecipe(now, r.getUses(), r.getMaxUses(), r.hasExperienceReward(), r.getVillagerExperience(), r.getPriceMultiplier(),
                r.getDemand(), r.getSpecialPrice(), r.shouldIgnoreDiscounts());
        out.setIngredients(r.getIngredients());
        return out;
    }

    static boolean hasMending(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta() instanceof EnchantmentStorageMeta s ? s.hasStoredEnchant(Enchantment.MENDING) : item.getEnchantmentLevel(Enchantment.MENDING) > 0;
    }

    // ---------------------------------------------------------------- loot

    /** Lowest, so that loot of our own (LootBooks) comes after it. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLoot(LootGenerateEvent e) {
        if (on("loot")) {
            List<ItemStack> loot = new ArrayList<>(e.getLoot());
            if (cleanAll(loot, EnchantmentTagKeys.ON_RANDOM_LOOT)) {
                e.setLoot(loot);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVault(BlockDispenseLootEvent e) {
        if (on("vaults")) {
            List<ItemStack> loot = new ArrayList<>(e.getDispensedLoot());
            if (cleanAll(loot, EnchantmentTagKeys.ON_RANDOM_LOOT)) {
                e.setDispensedLoot(loot);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (on("fishing") && e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof Item item) {
            ItemStack before = item.getItemStack();
            if (hasMending(before)) {
                item.setItemStack(clean(before, EnchantmentTagKeys.ON_RANDOM_LOOT));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBarter(PiglinBarterEvent e) {
        if (on("bartering")) {
            cleanAll(e.getOutcome(), EnchantmentTagKeys.ON_RANDOM_LOOT);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        if (on("mob-drops") && !(e.getEntity() instanceof Player)) {
            cleanAll(e.getDrops(), EnchantmentTagKeys.ON_RANDOM_LOOT);
        }
    }
}
