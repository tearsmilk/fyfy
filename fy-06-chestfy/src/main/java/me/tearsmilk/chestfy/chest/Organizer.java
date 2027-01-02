package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The buttons "sort" and "search" of the storage menu. */
public final class Organizer {

    private static final int LONGEST_SEARCH = 24;

    /** Blocks first, then things of one kind together: all swords, all planks, all ingots. */
    private static final Comparator<Entry> ORDER = Comparator.<Entry>comparingInt(e -> e.item.getType().isBlock() ? 0 : 1)
            .thenComparing(e -> e.kind)
            .thenComparing(e -> e.item.getType().name())
            .thenComparing(e -> e.name)
            .thenComparingInt(e -> e.data)
            .thenComparing(e -> e.item.getAmount(), Comparator.reverseOrder());

    private final ChestFyPlugin plugin;

    public Organizer(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- sorting -----------------------------------------------------------------------------

    /** Merge equal stacks and lay everything out from the first slot on. Nothing is ever dropped. */
    public void sort(Session session) {
        Storage storage = session.storage;
        synchronized (storage) {
            if (session.sorted == storage.revision()) {
                return; // nothing has changed since the last click
            }
            List<ItemStack> before = new ArrayList<>();
            boolean dense = storage.last() + 1 == storage.used();
            for (int slot : storage.occupied()) {
                before.add(storage.get(slot));
            }
            List<ItemStack> after = arrange(before);
            if (dense && after.equals(before)) {
                session.sorted = storage.revision();
                return; // already in order: no write to the disk for impatient fingers
            }
            storage.drain();
            // With fewer slots than stacks the rest stays above the limit, where it can be taken out.
            for (int i = 0; i < after.size(); i++) {
                storage.set(i, after.get(i));
            }
            session.touched = true;
            session.sorted = storage.revision();
        }
        plugin.icons().sound(session.viewer, "sort");
        plugin.sessions().refresh(storage);
    }

    static List<ItemStack> arrange(List<ItemStack> items) {
        List<Loose> loose = new ArrayList<>();
        Map<ItemStack, List<Loose>> alike = new HashMap<>();
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack item : items) {
            int max = Math.max(1, item.getMaxStackSize());
            if (item.getAmount() >= max) {
                out.add(item); // full, or oversized by another plugin: splitting would need more slots
            } else {
                // The Bukkit copy only finds candidates quickly: it leaves out data that Bukkit does
                // not know, so the game's own comparison decides and the real item is what is kept.
                ItemStack key = new ItemStack(item);
                key.setAmount(1);
                List<Loose> candidates = alike.computeIfAbsent(key, k -> new ArrayList<>(1));
                Loose same = null;
                for (Loose l : candidates) {
                    if (same == null && l.item.isSimilar(item)) {
                        same = l;
                    }
                }
                if (same == null) {
                    same = new Loose(item);
                    candidates.add(same);
                    loose.add(same);
                }
                same.count += item.getAmount();
            }
        }
        for (Loose l : loose) {
            int max = Math.max(1, l.item.getMaxStackSize());
            for (long left = l.count; left > 0; left -= max) {
                ItemStack stack = l.item.clone();
                stack.setAmount((int) Math.min(left, max));
                out.add(stack);
            }
        }
        List<Entry> entries = new ArrayList<>();
        for (ItemStack item : out) {
            entries.add(new Entry(item));
        }
        entries.sort(ORDER);
        out.clear();
        for (Entry e : entries) {
            out.add(e.item);
        }
        return out;
    }

    /** Items that are not full stacks yet. */
    private static final class Loose {
        final ItemStack item;
        long count;

        Loose(ItemStack item) {
            this.item = item;
        }
    }

    /** Reading item data is slow, so it happens once per stack and not once per comparison. */
    private static final class Entry {
        final ItemStack item;
        /** The last word of the id: SWORD, PLANKS. */
        final String kind;
        final String name;
        final int data;

        Entry(ItemStack item) {
            ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
            this.item = item;
            this.kind = item.getType().name().substring(item.getType().name().lastIndexOf('_') + 1);
            this.name = meta == null ? "" : ItemNames.custom(meta);
            this.data = meta == null ? 0 : meta.hashCode();
        }
    }

    // ---- searching ------------------------------------------------------------------------------

    /** The button: ask for a text, or show everything again while a search is on. */
    public void clickSearch(Player player, Session session) {
        plugin.icons().sound(player, "search");
        if (session.filtered()) {
            plugin.chestMenu().filter(session, null, "");
            return;
        }
        UUID owner = session.storage.owner();
        plugin.menuListener().ask(player, "search.ask", typed -> found(player, owner, typed));
    }

    private void found(Player player, UUID owner, String typed) {
        if (player.isDead() || !player.hasPermission(player.getUniqueId().equals(owner) ? "chestfy.use" : "chestfy.admin")) {
            return;
        }
        String text = clean(typed);
        String word = text.toLowerCase(Locale.ROOT);
        boolean cancel = text.isEmpty() || word.equals("-") || word.equals("cancel") || word.equals("\u043e\u0442\u043c\u0435\u043d\u0430");
        plugin.sessions().reopen(player, owner,
                cancel ? null : ItemNames.search(text, plugin.messages().section("search-words")), cancel ? "" : text);
    }

    /** The text is shown in the menu: a player must not smuggle colours, placeholders or glyphs into it. */
    static String clean(String typed) {
        String text = typed.replaceAll("[%&<>{}#\u00a7\\p{Cntrl}]", "").trim();
        return text.length() > LONGEST_SEARCH ? text.substring(0, LONGEST_SEARCH).trim() : text;
    }
}
