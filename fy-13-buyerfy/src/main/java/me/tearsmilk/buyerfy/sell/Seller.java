package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.api.BuyerSellEvent;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Deal;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.core.Sale;
import me.tearsmilk.buyerfy.core.Want;
import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * A sale from the first look into the inventory to the money, in one go on the thread of the player: nothing of him can
 * happen in between. The order is what makes it safe when the server dies: reserve, take the items and save them with a
 * mark, write the line, pay, write that it is paid. {@link Settler} finishes whatever was cut off.
 */
public final class Seller {

    /** What the player asked for. */
    public static final class Ask {
        final String key;
        final boolean season;
        final String week;
        final int amount;
        final int slot;
        final boolean onlySeason;

        private Ask(String key, boolean season, String week, int amount, int slot, boolean onlySeason) {
            this.key = key;
            this.season = season;
            this.week = week;
            this.amount = amount;
            this.slot = slot;
            this.onlySeason = onlySeason;
        }

        /** @param week the seasonal goods the player has seen, null = whatever they are now */
        public static Ask one(String key, boolean season, String week, int amount) {
            return new Ask(key, season, week, amount, -1, false);
        }

        public static Ask everything(boolean onlySeason) {
            return new Ask(null, false, null, Integer.MAX_VALUE, -1, onlySeason);
        }

        public static Ask slot(int slot, int amount) {
            return new Ask(null, false, null, amount, slot, false);
        }
    }

    /** Slots with items that count as the same goods. */
    private static final class Pile {
        final Set<String> as = new LinkedHashSet<>();
        final List<Want.Ref> refs = new ArrayList<>();
        final List<Integer> slots = new ArrayList<>();
        int amount;
    }

    /** The slots before the sale, and how much is left in each. */
    private static final class Taken {
        final Map<Integer, ItemStack> old;
        final Map<Integer, Integer> left;

        Taken(Map<Integer, ItemStack> old, Map<Integer, Integer> left) {
            this.old = old;
            this.left = left;
        }

        void back(Player p) {
            putBack(p, old, left);
        }
    }

    private final BuyerFyPlugin plugin;
    /** Whoever is in the middle of a sale: a listener of the event may try to sell again. */
    private final Set<UUID> selling = ConcurrentHashMap.newKeySet();

    private final Map<UUID, Long> lastSale = new ConcurrentHashMap<>();

    public Seller(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** The best multiplier of his rank. */
    public double rank(Player p) {
        double best = 1;
        for (Map.Entry<String, Double> e : plugin.catalog().multipliers.entrySet()) {
            // isPermissionSet keeps operators from getting every multiplier by accident
            for (String node : new String[] {"buyerfy.multiplier." + e.getKey(), "group." + e.getKey()}) {
                if (e.getValue() > best && p.isPermissionSet(node) && p.hasPermission(node)) {
                    best = e.getValue();
                }
            }
        }
        return best;
    }

    /** On the thread of the player. Tells him what happened. @return whether something was sold */
    public boolean sell(Player p, Ask ask) {
        String no = p.hasPermission("buyerfy.sell") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
            return false;
        }
        if (p.getGameMode() == GameMode.CREATIVE && !plugin.getConfig().getBoolean("sell.in-creative", false)) {
            plugin.messages().send(p, "sell.creative");
            return false;
        }
        // every sale saves the player: an autoclicker shall not do that twenty times a second
        long now = System.nanoTime();
        Long last = lastSale.get(p.getUniqueId());
        if (p.isDead() || ask.amount <= 0 || last != null && now - last < plugin.getConfig().getLong("sell.cooldown-millis", 100) * 1_000_000L
                || !selling.add(p.getUniqueId())) {
            return false;
        }
        lastSale.put(p.getUniqueId(), now);
        try {
            if (plugin.settler().marked(p)) {
                plugin.settler().check(p);
            }
            if (plugin.settler().marked(p) || !plugin.settler().settle(p.getUniqueId())) {
                plugin.messages().send(p, "sell.unfinished");
                return false;
            }
            boolean sold = false;
            String problem = null;
            for (String currency : currencies(p, ask)) {
                String answer = sell(p, ask, currency);
                sold |= answer == null;
                problem = problem == null ? answer : problem;
            }
            if (!sold) {
                plugin.messages().send(p, problem == null ? "sell.nothing" : problem);
                plugin.sound(p, "refused");
            }
            return sold;
        } finally {
            selling.remove(p.getUniqueId());
        }
    }

    private Set<String> currencies(Player p, Ask ask) {
        Set<String> out = new LinkedHashSet<>();
        for (Pile pile : piles(p, ask)) {
            for (Want.Ref r : pile.refs) {
                Goods g = plugin.market().goods(r.key, r.season);
                out.add(g == null ? "" : g.currency);
            }
        }
        return out;
    }

    /** Only the 36 slots of the inventory: no armour, no off hand, nothing on the cursor. */
    private List<Pile> piles(Player p, Ask ask) {
        Map<String, Pile> out = new LinkedHashMap<>();
        ItemStack[] storage = p.getInventory().getStorageContents();
        for (int slot = 0; slot < storage.length; slot++) {
            if (storage[slot] == null || ask.slot >= 0 && ask.slot != slot) {
                continue;
            }
            List<Want.Ref> refs = refs(storage[slot], ask);
            if (refs.isEmpty()) {
                continue;
            }
            StringBuilder name = new StringBuilder();
            refs.forEach(r -> name.append(r.season ? "~" : "").append(r.key).append(','));
            Pile pile = out.computeIfAbsent(name.toString(), k -> new Pile());
            if (pile.refs.isEmpty()) {
                pile.refs.addAll(refs);
            }
            pile.slots.add(slot);
            pile.amount += storage[slot].getAmount();
        }
        return new ArrayList<>(out.values());
    }

    private List<Want.Ref> refs(ItemStack item, Ask ask) {
        List<Want.Ref> out = new ArrayList<>();
        if (ask.key != null) {
            if ((ask.season ? plugin.seasonMatcher() : plugin.matcher()).find(item).stream().anyMatch(g -> g.key.equals(ask.key))) {
                out.add(new Want.Ref(ask.key, ask.season, ask.week));
            }
            return out;
        }
        if (ask.onlySeason || ask.slot >= 0 || plugin.getConfig().getBoolean("sell.all-takes-season", true)) {
            plugin.seasonMatcher().find(item).forEach(g -> out.add(new Want.Ref(g.key, true, null)));
        }
        if (!ask.onlySeason) {
            plugin.matcher().find(item).forEach(g -> out.add(new Want.Ref(g.key, false, null)));
        }
        return out;
    }

    /** @return null when it was sold, otherwise the text that says why not */
    private String sell(Player p, Ask ask, String currency) {
        Market market = plugin.market();
        Economy economy = plugin.economy().resolve(currency);
        double before = economy == null ? Double.NaN : Payer.balance(economy, p);
        if (Double.isNaN(before)) {
            return "sell.no-economy";
        }
        List<Pile> piles = piles(p, ask);
        List<Want> wants = new ArrayList<>();
        int rest = ask.amount;
        for (Pile pile : piles) {
            Want w = new Want(Math.min(rest, pile.amount));
            w.as.addAll(pile.refs);
            wants.add(w);
            rest -= w.amount;
        }
        Deal deal = market.reserve(p.getUniqueId(), rank(p), p.hasPermission("buyerfy.bypass.limit"), p.hasPermission("buyerfy.bypass.season"),
                currency, wants, economy.whole(), Clock.now());
        if (deal.no != null) {
            return "sell." + deal.no.name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
        boolean done = false;
        Sale sale = null;
        try {
            BuyerSellEvent event = new BuyerSellEvent(p, names(deal, false), names(deal, true), deal.total, economy.id());
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return "sell.cancelled";
            }
            Taken taken = take(p, ask, piles, deal);
            if (taken == null) {
                return "sell.moved";
            }
            sale = market.sale(deal, UUID.randomUUID().toString().replace("-", "").substring(0, 16), p.getName(), economy.id(), Clock.now());
            // a listener may have paid or taken money for something else
            sale.before = Payer.balance(economy, p);
            if (Double.isNaN(sale.before)) {
                taken.back(p);
                return "sell.no-economy";
            }
            try {
                plugin.settler().mark(p, sale);
                p.saveData(); // the inventory without the items and the mark are on the disk together
                market.taken(sale);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "A sale of " + p.getName() + " could not be written down, he keeps his items", e);
                taken.back(p);
                plugin.settler().unmark(p);
                p.saveData();
                return "sell.failed";
            }
            done = true;
            switch (Payer.pay(economy, p, sale.sum, sale.before)) {
                case PAID:
                    market.paid(deal, sale);
                    plugin.settler().unmark(p);
                    tell(p, deal, economy);
                    return null;
                case REFUSED:
                    market.returning(sale);
                    taken.back(p);
                    plugin.settler().markReturned(p, sale);
                    p.saveData();
                    market.refused(deal, sale);
                    plugin.settler().unmark(p);
                    return "sell.failed";
                default:
                    plugin.settler().unmark(p);
                    plugin.getLogger().warning("The economy " + economy.id() + " did not say whether it paid " + sale.sum + " to " + p.getName() + ". The balance is compared again soon.");
                    return "sell.unfinished";
            }
        } catch (IOException e) { // the line about giving back: the balance decides later, like after any unclear answer
            plugin.settler().unmark(p);
            return "sell.unfinished";
        } finally {
            if (done) {
                market.unclear(deal, sale); // does nothing when the sale has come to its end
            } else {
                market.cancel(deal);
            }
        }
    }

    private static Map<String, Integer> names(Deal deal, boolean season) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Deal.Part part : deal.parts) {
            if (part.season == season) {
                out.merge(part.goods.key, part.amount, Integer::sum);
            }
        }
        return out;
    }

    /**
     * Listeners of the event may have changed the inventory, so it is counted once more.
     *
     * @return null when something is missing; nothing was taken then
     */
    private Taken take(Player p, Ask ask, List<Pile> piles, Deal deal) {
        PlayerInventory inventory = p.getInventory();
        Map<Integer, ItemStack> old = new LinkedHashMap<>();
        Map<Integer, Integer> left = new LinkedHashMap<>();
        for (int i = 0; i < piles.size(); i++) {
            int rest = deal.amount(i);
            Pile pile = piles.get(i);
            List<Integer> slots = new ArrayList<>(pile.slots);
            Collections.reverse(slots); // the hotbar comes last
            for (int slot : slots) {
                ItemStack item = rest > 0 ? inventory.getItem(slot) : null;
                if (item == null || !same(refs(item, ask), pile.refs)) {
                    continue;
                }
                int n = Math.min(rest, item.getAmount());
                old.put(slot, item.clone());
                left.put(slot, item.getAmount() - n);
                rest -= n;
            }
            if (rest > 0) {
                return null;
            }
        }
        left.forEach((slot, n) -> {
            ItemStack item = n <= 0 ? null : old.get(slot).clone();
            if (item != null) {
                item.setAmount(n);
            }
            inventory.setItem(slot, item);
        });
        return new Taken(old, left);
    }

    private static boolean same(List<Want.Ref> a, List<Want.Ref> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).key.equals(b.get(i).key) || a.get(i).season != b.get(i).season) {
                return false;
            }
        }
        return true;
    }

    /** The slots are as the sale left them, unless a listener has put something there: then the items go wherever there is room. */
    private static void putBack(Player p, Map<Integer, ItemStack> old, Map<Integer, Integer> left) {
        List<ItemStack> rest = new ArrayList<>();
        old.forEach((slot, item) -> {
            ItemStack now = p.getInventory().getItem(slot);
            int n = left.get(slot);
            if (n == 0 && (now == null || now.getType() == Material.AIR) || n > 0 && item.isSimilar(now) && now.getAmount() == n) {
                p.getInventory().setItem(slot, item);
            } else {
                ItemStack back = item.clone();
                back.setAmount(item.getAmount() - n);
                rest.add(back);
            }
        });
        for (ItemStack item : rest) {
            p.getInventory().addItem(item).values().forEach(more -> p.getWorld().dropItem(p.getLocation(), more));
        }
    }

    private void tell(Player p, Deal deal, Economy economy) {
        String price = plugin.money(economy, deal.total);
        Deal.Part first = deal.parts.get(0);
        boolean single = deal.parts.stream().allMatch(x -> x.goods.key.equals(first.goods.key) && x.season == first.season);
        plugin.messages().send(p, single ? "sell.sold" : "sell.sold-many", "amount", String.valueOf(deal.amount()), "price", price, "item",
                plugin.name(first.goods, first.season), "kinds", String.valueOf(deal.parts.stream().map(x -> (x.season ? "~" : "") + x.goods.key).distinct().count()));
        if (deal.over > 0) {
            plugin.messages().send(p, "sell.over", "count", String.valueOf(deal.over));
        }
        plugin.sound(p, "sold");
    }
}
