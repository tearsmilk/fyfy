package me.tearsmilk.systematic.title;

import io.papermc.paper.datacomponent.DataComponentTypes;
import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.TitleChangeEvent;
import me.tearsmilk.systematic.api.Titles;
import me.tearsmilk.systematic.gui.Icons;
import me.tearsmilk.systematic.pebble.Pebble;
import me.tearsmilk.systematic.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** Titles: the collection, the tags, and what keeps a tag from being lost or used twice. */
public final class TitleMechanic implements Titles, Listener {

    /** The copy a tag stands for. */
    private static final NamespacedKey COPY = new NamespacedKey("systematic", "title");
    /** Which title: it must be the title of the copy. */
    private static final NamespacedKey KIND = new NamespacedKey("systematic", "title_id");
    /** The token of this tag: only the newest tag of a copy counts. */
    private static final NamespacedKey TOKEN = new NamespacedKey("systematic", "title_token");

    private final SystematicPlugin plugin;
    private final TitleBook book;
    private volatile TitleRules rules = new TitleRules(null, new ArrayList<>());

    public TitleMechanic(SystematicPlugin plugin, TitleBook book) {
        this.plugin = plugin;
        this.book = book;
    }

    public void load(ConfigurationSection settings, List<String> problems) {
        rules = new TitleRules(settings, problems);
    }

    public TitleBook book() {
        return book;
    }

    public TitleRules rules() {
        return rules;
    }

    // ---------------------------------------------------------------- the API

    @Override
    public boolean isReady() {
        return true;
    }

    @Override
    public boolean isTitleTag(ItemStack item) {
        return item != null && item.getType() == Material.NAME_TAG && item.getPersistentDataContainer().has(COPY, PersistentDataType.LONG);
    }

    /** 0 when it is no tag. */
    public static long copyOf(ItemStack item) {
        if (item == null || item.getType() != Material.NAME_TAG) {
            return 0;
        }
        Long n = item.getPersistentDataContainer().get(COPY, PersistentDataType.LONG);
        return n == null ? 0 : n;
    }

    static long tokenOf(ItemStack item) {
        Long n = item == null ? null : item.getPersistentDataContainer().get(TOKEN, PersistentDataType.LONG);
        return n == null ? 0 : n;
    }

    /** The copy of this item when the item is its present tag: the right token and the right title. Null otherwise. */
    private TitleBook.Copy current(ItemStack item) {
        long id = copyOf(item);
        TitleBook.Copy c = id == 0 ? null : book.get(id);
        if (c == null || !book.isOut(id, tokenOf(item)) || !c.title().equals(item.getPersistentDataContainer().get(KIND, PersistentDataType.STRING))) {
            return null;
        }
        return c;
    }

    @Override
    public String tagTitleId(ItemStack item) {
        long n = copyOf(item);
        if (n == 0) {
            return null;
        }
        TitleBook.Copy c = book.get(n);
        return c != null ? c.title() : item.getPersistentDataContainer().get(KIND, PersistentDataType.STRING);
    }

    @Override
    public String text(String titleId) {
        TitleRules.Title t = rules.get(titleId);
        return t == null ? null : Messages.format(null, t.text());
    }

    @Override
    public String rarity(String titleId) {
        TitleRules.Title t = rules.get(titleId);
        return t == null ? null : t.rarity().id();
    }

    @Override
    public int rarityOrder(String titleId) {
        TitleRules.Title t = rules.get(titleId);
        return t == null ? 0 : t.rarity().order();
    }

    /** Null when he has none, or it is not in the file any more. */
    public TitleRules.Title active(UUID player) {
        TitleBook.Copy c = player == null ? null : book.get(book.active(player));
        return c == null ? null : rules.get(c.title());
    }

    @Override
    public String activeTitle(UUID player) {
        TitleRules.Title t = active(player);
        return t == null ? "" : Messages.format(null, t.text());
    }

    @Override
    public String activeTitleId(UUID player) {
        TitleRules.Title t = active(player);
        return t == null ? "" : t.id();
    }

    @Override
    public boolean give(UUID player, String name, String titleId, String reason) {
        if (player == null || rules.get(titleId) == null) {
            return false;
        }
        try {
            book.add(player, name, rules.get(titleId).id(), reason);
            return true;
        } catch (IOException e) {
            broken(e);
            return false;
        }
    }

    @Override
    public boolean transfer(ItemStack tag, UUID newOwner, String name, String reason) {
        TitleBook.Copy c = current(tag);
        if (c == null || newOwner == null) {
            return false;
        }
        try {
            return book.owner(c.id(), tokenOf(tag), newOwner, name, reason);
        } catch (IOException e) {
            broken(e);
            return false;
        }
    }

    /** The tags he carries (and has in his ender chest) are his: after a wipe they come back to him. */
    public void claim(Player p, String why) {
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return; // what creative mode can make does not decide whose a title is
        }
        for (Inventory inv : new Inventory[] {p.getInventory(), p.getEnderChest()}) {
            for (ItemStack item : inv.getContents()) {
                TitleBook.Copy c = copyOf(item) == 0 ? null : current(item);
                if (c != null) {
                    if (!p.getUniqueId().equals(c.owner())) {
                        try {
                            book.owner(c.id(), tokenOf(item), p.getUniqueId(), p.getName(), why);
                        } catch (IOException e) {
                            broken(e);
                            return;
                        }
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && isTitleTag(e.getItem().getItemStack())) {
            transfer(e.getItem().getItemStack(), p.getUniqueId(), p.getName(), "picked up");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent e) { // a chest, a trade: what he has now is his
        if (e.getPlayer() instanceof Player p) {
            plugin.sched().entityLater(p, () -> claim(p, "in his inventory"), 1L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        claim(e.getPlayer(), "in his inventory");
    }

    // ---------------------------------------------------------------- what a player does

    /** @param id 0 = none. @return false when it is not his */
    public boolean activate(Player p, long id) {
        UUID who = p.getUniqueId();
        String before = activeTitle(who);
        String beforeId = activeTitleId(who);
        try {
            if (!book.activate(who, id)) {
                return false;
            }
        } catch (IOException e) {
            broken(e);
            return false;
        }
        changed(who, beforeId, before);
        return true;
    }

    /** One of his copies becomes a tag in his inventory. @return the path of the message for him */
    public String tag(Player p, long id) {
        UUID who = p.getUniqueId();
        TitleBook.Copy c = book.get(id);
        if (c == null || c.state() != TitleBook.State.IN || !who.equals(c.owner())) {
            return "titles.not-yours";
        }
        int slot = p.getInventory().firstEmpty();
        if (slot < 0 || slot > 35) {
            return "titles.no-room";
        }
        long now = System.currentTimeMillis();
        if (now - lastTag.getOrDefault(who, 0L) < 1000) { // the file of the player is saved for each: not faster than once a second
            return "titles.too-fast";
        }
        lastTag.put(who, now);
        String before = activeTitle(who);
        String beforeId = activeTitleId(who);
        try {
            long token = book.tag(who, id);
            if (token == 0) {
                return "titles.not-yours";
            }
            p.getInventory().setItem(slot, item(id, token, c.title()));
            p.saveData(); // his file has it for sure before it counts as a tag
            book.out(id);
        } catch (IOException e) {
            broken(e);
            return "titles.failed";
        }
        changed(who, beforeId, before);
        return "titles.tagged";
    }

    private final java.util.Map<UUID, Long> lastTag = new java.util.concurrent.ConcurrentHashMap<>();

    /** The tag of one copy. */
    public ItemStack item(long id, long token, String titleId) {
        TitleRules.Title t = rules.get(titleId);
        ItemStack item = new ItemStack(Material.NAME_TAG);
        String[] values = values(t, titleId);
        item.editMeta(meta -> {
            meta.displayName(Pebble.text(t == null ? titleId : t.text()));
            meta.lore(Icons.lines(null, plugin.messages().rawList("titles.tag.lore"), values).stream().map(Pebble::text).toList());
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        });
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        item.editPersistentDataContainer(data -> {
            data.set(COPY, PersistentDataType.LONG, id);
            data.set(KIND, PersistentDataType.STRING, titleId);
            data.set(TOKEN, PersistentDataType.LONG, token);
        });
        return item;
    }

    /** The words of a title for texts: title, rarity, date. */
    public String[] values(TitleRules.Title t, String titleId) {
        String rarity = t == null ? "?" : "&" + t.rarity().color() + t.rarity().name();
        return new String[] {"title", t == null ? titleId : t.text(), "rarity", rarity, "date", t == null ? "" : t.date()};
    }

    private void use(Player p, EquipmentSlot hand) {
        ItemStack item = p.getInventory().getItem(hand);
        long id = copyOf(item);
        if (id == 0) {
            return;
        }
        if (book.get(id) == null) { // the journal does not know it (a damaged line): it stays, an admin can look
            plugin.getLogger().warning(p.getName() + " has a title tag of copy " + id + " that data/titles.txt does not know; it is left with him");
            plugin.messages().send(p, "titles.unknown");
            return;
        }
        boolean done;
        try {
            done = current(item) != null && book.use(id, tokenOf(item), p.getUniqueId(), p.getName());
        } catch (IOException e) {
            broken(e);
            plugin.messages().send(p, "titles.failed");
            return;
        }
        take(p, hand, item); // a dead one goes too; his file needs no save: after a crash the item is dead anyway
        if (done) {
            TitleBook.Copy c = book.get(id);
            TitleRules.Title t = c == null ? null : rules.get(c.title());
            plugin.messages().send(p, "titles.added", values(t, c == null ? "?" : c.title()));
            plugin.sound(p, "done");
        } else {
            plugin.getLogger().warning(p.getName() + " had a title tag whose copy " + id + " is no tag any more (a duplicate or used already): it is gone");
            plugin.messages().send(p, "titles.invalid");
            plugin.sound(p, "refused");
        }
    }

    private static void take(Player p, EquipmentSlot hand, ItemStack item) {
        if (item.getAmount() > 1) {
            item.setAmount(item.getAmount() - 1);
            p.getInventory().setItem(hand, item);
        } else {
            p.getInventory().setItem(hand, null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onUse(PlayerInteractEvent e) {
        if ((e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) && e.getHand() != null && isTitleTag(e.getItem())) {
            e.setCancelled(true);
            use(e.getPlayer(), e.getHand());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onName(PlayerInteractEntityEvent e) {
        if (isTitleTag(e.getPlayer().getInventory().getItem(e.getHand()))) { // it never names a mob
            e.setCancelled(true);
            use(e.getPlayer(), e.getHand());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onThrow(PlayerDropItemEvent e) {
        if (isTitleTag(e.getItemDrop().getItemStack())) {
            e.setCancelled(true);
            plugin.messages().send(e.getPlayer(), "titles.no-throw");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        if (e.getKeepInventory()) {
            return;
        }
        for (Iterator<ItemStack> it = e.getDrops().iterator(); it.hasNext(); ) {
            ItemStack item = it.next();
            if (isTitleTag(item)) {
                it.remove();
                e.getItemsToKeep().add(item);
            }
        }
    }

    /** Tags that were on their way when the server died: in his saved inventory, or never arrived. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        List<TitleBook.Copy> open = book.pending(p.getUniqueId());
        if (open.isEmpty()) {
            claim(p, "in his inventory");
            return;
        }
        List<Long> carried = new ArrayList<>();
        for (Inventory inv : new Inventory[] {p.getInventory(), p.getEnderChest()}) {
            for (ItemStack item : inv.getContents()) {
                TitleBook.Copy c = copyOf(item) == 0 ? null : current(item);
                if (c != null) {
                    carried.add(c.id());
                }
            }
        }
        for (TitleBook.Copy c : open) {
            try {
                if (carried.contains(c.id())) {
                    book.out(c.id());
                } else {
                    book.back(c.id());
                    plugin.getLogger().info(p.getName() + ": a title tag never arrived before the server stopped, the title is in his collection again");
                }
            } catch (IOException ex) {
                broken(ex);
            }
        }
        claim(p, "in his inventory");
    }

    private void changed(UUID who, String beforeId, String before) {
        String afterId = activeTitleId(who);
        if (!afterId.equals(beforeId) || !activeTitle(who).equals(before)) {
            TitleChangeEvent event = new TitleChangeEvent(who, beforeId, before, afterId, activeTitle(who));
            if (Bukkit.isPrimaryThread()) {
                Bukkit.getPluginManager().callEvent(event);
            } else {
                plugin.sched().globalLater(() -> Bukkit.getPluginManager().callEvent(event), 1L);
            }
        }
    }

    private void broken(IOException e) {
        plugin.getLogger().log(Level.SEVERE, "data/titles.txt cannot be written, nothing has changed", e);
    }
}
