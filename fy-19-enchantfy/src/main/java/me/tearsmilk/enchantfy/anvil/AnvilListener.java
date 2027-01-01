package me.tearsmilk.enchantfy.anvil;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.anvil.AnvilRules.Act;
import me.tearsmilk.enchantfy.anvil.AnvilRules.Decision;
import me.tearsmilk.enchantfy.api.BookFuseEvent;
import me.tearsmilk.enchantfy.api.EnchantApplyEvent;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Fusion;
import me.tearsmilk.enchantfy.item.Gear;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Our books in the anvil. The game never hands out a result of ours: every click on the result is cancelled and done
 * here, inputs first taken, then the result given, all within the one click. So no click kind can copy anything.
 */
public final class AnvilListener implements Listener {

    private static final int RESULT = 2;

    private final EnchantFyPlugin plugin;

    public AnvilListener(EnchantFyPlugin plugin) {
        this.plugin = plugin;
    }

    private int cost(Decision d) {
        return plugin.anvilCost(d.act() == Act.FUSE ? "fuse" : "apply");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepare(PrepareAnvilEvent e) {
        AnvilInventory inv = e.getInventory();
        Decision d = plugin.rules().decide(inv.getFirstItem(), inv.getSecondItem());
        switch (d.act()) {
            case VANILLA -> keepHigh(e, inv.getFirstItem(), inv.getSecondItem());
            case REFUSE -> e.setResult(null);
            case FUSE, APPLY -> {
                e.setResult(d.result());
                AnvilView view = e.getView();
                view.setMaximumRepairCost(Integer.MAX_VALUE);
                view.setRepairItemCountCost(0);
                view.setRepairCost(cost(d));
            }
        }
    }

    /** The game lowers levels above its usual highest one when two items are joined; here they stay, and our own ones come along. */
    private void keepHigh(PrepareAnvilEvent e, ItemStack left, ItemStack right) {
        ItemStack result = e.getResult();
        if (result == null || result.getType().isAir() || left == null || right == null) {
            return;
        }
        if (Gear.has(result, Enchantment.VANISHING_CURSE) && (ofBooks(right) || ofBooks(left) && !Gear.has(left, Enchantment.VANISHING_CURSE))) {
            e.setResult(null); // what the books give never meets Curse of Vanishing, and no result takes nothing from the player
            return;
        }
        boolean mending = Gear.ownMending(left) || Gear.ownMending(right);
        if (!plugin.getConfig().getBoolean("anvil.keep-high-levels", true)) {
            if (mending) {
                e.setResult(ownMending(result.clone()));
            }
            return;
        }
        Map<Enchantment, Integer> high = new HashMap<>();
        for (ItemStack side : new ItemStack[] {left, right}) {
            Map<Enchantment, Integer> all = side.getItemMeta() instanceof EnchantmentStorageMeta s ? s.getStoredEnchants() : side.getEnchantments();
            all.forEach((en, lv) -> {
                if (lv > en.getMaxLevel()) {
                    high.merge(en, lv, Math::max);
                }
            });
        }
        Set<String> ids = new HashSet<>();
        if (right.getType() == left.getType()) {
            ids.addAll(plugin.gear().custom(right).keySet());
        }
        if (high.isEmpty() && ids.isEmpty() && !mending) {
            return;
        }
        ItemStack out = result.clone();
        out.editMeta(meta -> {
            high.forEach((en, lv) -> {
                if (meta instanceof EnchantmentStorageMeta s) {
                    if (s.getStoredEnchantLevel(en) > 0 && s.getStoredEnchantLevel(en) < lv) {
                        s.addStoredEnchant(en, lv, true);
                    }
                } else if (meta.getEnchantLevel(en) > 0 && meta.getEnchantLevel(en) < lv) {
                    meta.addEnchant(en, lv, true);
                }
            });
        });
        if (mending) {
            ownMending(out);
        }
        for (String id : ids) {
            EnchantType t = plugin.registry().get(id);
            int want = Math.max(plugin.gear().level(left, id), plugin.gear().level(right, id));
            if (t != null && plugin.gear().level(out, id) < want) {
                plugin.gear().set(out, t, want);
            }
        }
        e.setResult(out);
    }

    /** The mark of our Mending goes along with it. */
    private static ItemStack ownMending(ItemStack out) {
        out.editMeta(meta -> {
            if (meta.hasEnchant(Enchantment.MENDING) || meta instanceof EnchantmentStorageMeta s && s.hasStoredEnchant(Enchantment.MENDING)) {
                meta.getPersistentDataContainer().set(Gear.MENDING, PersistentDataType.BYTE, (byte) 1);
            }
        });
        return out;
    }

    /** Whether an item carries something only our books give: an enchantment of our own or a level above the usual highest one. */
    private boolean ofBooks(ItemStack item) {
        return !plugin.gear().custom(item).isEmpty() || item.getEnchantments().entrySet().stream().anyMatch(x -> x.getValue() > x.getKey().getMaxLevel());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView() instanceof AnvilView view) || !(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        AnvilInventory inv = view.getTopInventory();
        if (e.getClickedInventory() != null && !e.getClickedInventory().equals(inv) && plugin.books().isPreview(e.getCurrentItem())) {
            e.setCancelled(true);
            e.setCurrentItem(null); // it must never be anywhere else
            return;
        }
        boolean result = e.getRawSlot() == RESULT;
        boolean collect = e.getClick() == ClickType.DOUBLE_CLICK || e.getAction() == InventoryAction.COLLECT_TO_CURSOR;
        if (!result && !collect) {
            return;
        }
        Decision d = plugin.rules().decide(inv.getFirstItem(), inv.getSecondItem());
        if (!d.ours()) {
            return;
        }
        e.setCancelled(true);
        if (result && d.act() != Act.REFUSE) {
            take(view, inv, p, e.getClick(), d);
        }
    }

    private void take(AnvilView view, AnvilInventory inv, Player p, ClickType click, Decision d) {
        boolean shift = click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT;
        boolean hand = click == ClickType.LEFT || click == ClickType.RIGHT;
        if (!shift && !hand || hand && view.getCursor() != null && !view.getCursor().getType().isAir()) {
            return;
        }
        int cost = cost(d);
        boolean free = p.getGameMode() == GameMode.CREATIVE;
        if (!free && p.getLevel() < cost) {
            plugin.messages().send(p, "anvil.no-xp", "cost", String.valueOf(cost));
            return;
        }
        if (shift && p.getInventory().firstEmpty() < 0) {
            plugin.messages().send(p, "anvil.no-room");
            return;
        }
        EnchantType type = d.type();
        ItemStack out;
        int level;
        if (d.act() == Act.FUSE) {
            BookFuseEvent ev = new BookFuseEvent(p, type, d.level(), Fusion.fuse(type, d.level(), () -> ThreadLocalRandom.current().nextDouble(100)));
            plugin.getServer().getPluginManager().callEvent(ev);
            if (ev.isCancelled()) {
                return;
            }
            level = ev.getResult();
            out = plugin.books().create(type, level);
        } else {
            level = d.level();
            out = d.result();
            EnchantApplyEvent ev = new EnchantApplyEvent(p, type, level, out);
            plugin.getServer().getPluginManager().callEvent(ev);
            if (ev.isCancelled()) {
                return;
            }
        }
        // the inputs go first, in this very click; both are single things (AnvilRules checked it)
        inv.setFirstItem(null);
        inv.setSecondItem(null);
        inv.setResult(null);
        if (shift) {
            p.getInventory().addItem(out).values().forEach(x -> p.getWorld().dropItem(p.getLocation(), x));
        } else {
            view.setCursor(out);
        }
        if (!free && cost > 0) {
            p.setLevel(p.getLevel() - cost);
        }
        String name = plugin.names().name(type);
        String shown = plugin.names().level(type, level);
        if (d.act() == Act.FUSE && type.whole(level)) {
            plugin.messages().send(p, "anvil.whole", "enchant", name);
        } else if (d.act() == Act.FUSE) {
            String key = level > d.level() ? "anvil.raised" : level < d.level() ? "anvil.lowered" : "anvil.kept";
            plugin.messages().send(p, key, "enchant", name, "level", shown);
        } else {
            plugin.messages().send(p, "anvil.applied", "enchant", name, "level", shown);
        }
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7f, 1f);
        plugin.sched().entity(p, p::updateInventory);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView() instanceof AnvilView view && e.getRawSlots().contains(RESULT)
                && plugin.rules().decide(view.getTopInventory().getFirstItem(), view.getTopInventory().getSecondItem()).ours()) {
            e.setCancelled(true);
        }
    }

}
