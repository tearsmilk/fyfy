package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.core.Lot;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/** "Торги": lots with a fixed price, bought whole or by the piece. */
public final class Market implements MarketActions {

    private final AuctionFyPlugin plugin;

    public Market(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    AuctionFyPlugin plugin() {
        return plugin;
    }

    // ---------------------------------------------------------------- texts

    String left(Lot lot) {
        return MarketText.left(lot.ends() - System.currentTimeMillis(), raw("market.time.hours", "{n}h "), raw("market.time.minutes", "{n}m "), raw("market.time.seconds", "{n}s"));
    }

    private String raw(String path, String def) {
        return plugin.messages().raw(path, def);
    }

    /** "Цена за 1 ед.", only when there is more than one. */
    private String unitLine(Lot lot) {
        return lot.amount() > 1 ? raw("market.unit", "") : "";
    }

    /** The words every lot text may use. */
    String[] values(Lot lot, String... more) {
        String[] base = {"seller", lot.sellerName(), "left", left(lot), "price", plugin.money(lot.price()), "unit", unitLine(lot), "unit-price", plugin.money(MarketRules.unit(lot)),
                "amount", String.valueOf(lot.amount())};
        String[] all = java.util.Arrays.copyOf(base, base.length + more.length);
        System.arraycopy(more, 0, all, base.length, more.length);
        return all;
    }

    @Override
    public List<String> lines(Player viewer, Lot lot) {
        String hints;
        if (lot.seller().equals(viewer.getUniqueId())) {
            hints = raw("market.hint-own", "");
        } else if (MarketRules.pieces(lot)) {
            hints = raw("market.hint-whole", "") + "\n" + raw("market.hint-pieces", "");
        } else if (lot.amount() > 1) {
            hints = raw("market.hint-whole", "") + "\n" + raw("market.hint-only-whole", "");
        } else {
            hints = raw("market.hint-whole", "");
        }
        return MarketText.fill(plugin.messages().rawList("market.lore"), values(lot, "hints", hints));
    }

    /** Below the item in the menus of buying: no time, it is about the price. */
    List<String> confirmLines(Lot lot) {
        return MarketText.fill(plugin.messages().rawList("market.confirm-lore"), values(lot));
    }

    // ---------------------------------------------------------------- buying

    @Override
    public void click(Player player, Lot lot, ClickType type) {
        UUID me = player.getUniqueId();
        String no = MarketRules.refusal(lot, me, lot.amount(), System.currentTimeMillis());
        if (no != null) {
            refuse(player, no);
            return;
        }
        boolean pieces = type.isRightClick() && MarketRules.pieces(lot);
        plugin.sound(player, pieces ? "pieces" : "confirm");
        if (pieces) {
            new BuyPieces(this, lot.id()).open(player);
        } else {
            new BuyWhole(this, lot.id()).open(player);
        }
    }

    void refuse(Player player, String why) {
        plugin.tell(player, "say." + why, null, 0);
        plugin.sound(player, "refused");
    }

    /** Through the engine of the core: it takes the lot first and the coins after, and it says how it went. */
    void buy(Player player, Lot seen, int n) {
        plugin.desk().buy(player.getUniqueId(), seen.id(), n, seen.cost(n));
        plugin.browser().again(player);
    }

    // ---------------------------------------------------------------- selling

    @Override
    public void sell(Player player, long price, boolean full) {
        // the price is for everything in his hand; one piece costs the division, see Lot.cost
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!hand.isEmpty() && MarketRules.tooCheap(price, full, hand.getAmount())) {
            plugin.tell(player, "market.too-cheap", null, hand.getAmount(), "price", plugin.money(price), "least", plugin.money(hand.getAmount()));
            plugin.sound(player, "refused");
            return;
        }
        plugin.selling().market(player, price, full); // it checks the hand and the most a lot may cost
    }

    @Override
    public void sellAuto(Player player) {
        if (!plugin.limits().mayAuto(player)) {
            plugin.tell(player, "market.auto-denied", null, 0);
            plugin.sound(player, "refused");
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.isEmpty()) {
            plugin.selling().market(player, 1, false); // "take something into your hand"
            return;
        }
        String title = plugin.goods().titleId(hand);
        if (title != null && hand.getAmount() > 1) {
            plugin.selling().market(player, 1, true); // "one at a time"
            return;
        }
        boolean pebble = plugin.goods().isPebble(hand);
        String server = plugin.server();
        long piece = MarketRules.auto(plugin.desk().lots(), l -> pebble ? l.pebble() && server.equals(l.server()) : title != null ? !l.pebble() && title.equals(plugin.goods().titleId(plugin.goods().one(l))) : !l.pebble() && plugin.goods().one(l).isSimilar(hand),
                player.getUniqueId(), System.currentTimeMillis(), title == null ? auto(plugin.getConfig()) : auto(plugin.getConfig()).upTo(plugin.getConfig().getLong("max-price", 1_000_000_000)));
        if (piece < 0) {
            plugin.tell(player, "market.auto-none", null, 0);
            plugin.sound(player, "refused");
            return;
        }
        long most = plugin.getConfig().getLong("max-price", 1_000_000_000);
        long total = MarketRules.total(piece, false, hand.getAmount(), most); // the market rule is for one piece
        if (total < 0) {
            plugin.tell(player, "market.total-too-high", null, hand.getAmount(), "price", plugin.money(piece), "max", plugin.money(most));
            plugin.sound(player, "refused");
            return;
        }
        plugin.tell(player, "market.auto-price", null, hand.getAmount(), "price", plugin.money(piece), "total", plugin.money(total));
        plugin.selling().market(player, total, false);
    }

    static MarketRules.Auto auto(FileConfiguration c) {
        MarketRules.Auto d = MarketRules.Auto.DEFAULT;
        return new MarketRules.Auto(Math.max(0, c.getLong("auto.minus", d.minus())), Math.max(0, c.getLong("auto.small-minus", d.smallMinus())), c.getLong("auto.border", d.border()),
                Math.max(1, c.getLong("auto.min", d.min())), Math.max(1, c.getLong("auto.max", d.max())));
    }
}
