package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.core.Desk;
import me.tearsmilk.auctionfy.gui.Goods;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Putting up what is in the hand. */
public final class Selling {

    private static final Pattern TIME = Pattern.compile("(\\d{1,5})(h|ч|m|м|min|мин|d|д)?");
    private final AuctionFyPlugin plugin;

    Selling(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** "5h", "5ч", "30m", "5" = hours. -1 = that is no time. */
    public static long seconds(String text) {
        Matcher m = TIME.matcher(text.toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return -1;
        }
        long n = Long.parseLong(m.group(1));
        String unit = m.group(2) == null ? "h" : m.group(2);
        return n < 1 ? -1 : n * (unit.equals("h") || unit.equals("ч") ? 3600 : unit.equals("d") || unit.equals("д") ? 86400 : 60);
    }

    private void say(Player p, String path, String... values) {
        plugin.tell(p, "sell." + path, null, 0, values);
        plugin.sound(p, "refused");
    }

    /** What is in his hand, when it can be sold; else he is told why not. */
    private ItemStack hand(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.isEmpty()) {
            say(p, "nothing");
            return null;
        }
        if (plugin.goods().forbidden(hand)) {
            say(p, "forbidden");
            return null;
        }
        if (!plugin.goods().isPebble(hand) && Goods.bytes(hand).length > plugin.getConfig().getInt("max-item-bytes", 200_000)) {
            say(p, "too-big");
            return null;
        }
        if (plugin.goods().isTitle(hand) && hand.getAmount() > 1) {
            say(p, "split");
            return null;
        }
        if (!plugin.stones().transfer(hand, p.getUniqueId(), p.getName())) { // it is his; the answer tells whether it is still good
            say(p, "dead-title");
            return null;
        }
        return hand;
    }

    /** What counts for a lot. @param keep seconds in the box, 0 = for ever */
    record Terms(long maxStart, long maxStep, long seconds, boolean timeFits, long keep) {}

    /**
     * @param title    on sale for a day whatever he says, waits in the box for ever, and only knows the limit of all prices
     * @param wanted   seconds, 0 = he has said nothing
     * @param usual    when he has said nothing
     * @param shortest and
     * @param longest  that he may say
     */
    static Terms terms(boolean title, long wanted, long usual, long shortest, long longest, long keep, long maxStart, long maxStep, long most) {
        if (title) {
            return new Terms(most, most, 24 * 3600, true, 0);
        }
        long time = wanted == 0 ? usual : wanted;
        return new Terms(Math.min(maxStart, most), Math.min(maxStep, most), time, wanted == 0 || time >= shortest && time <= longest, keep);
    }

    private Terms terms(Player p, ItemStack hand, long wanted) {
        Limits l = plugin.limits();
        var c = plugin.getConfig();
        if (plugin.goods().isPebble(hand)) {
            return new Terms(0, 0, l.pebbleSeconds(), true, l.pebbleKeep());
        }
        return terms(plugin.goods().isTitle(hand), wanted, l.usual(p), c.getLong("bids.shortest-minutes", 60) * 60, l.seconds(p), l.keep(p), c.getLong("bids.max-start", 50_000_000),
                c.getLong("bids.max-step", 5_000_000), c.getLong("bids.most", 1_000_000_000));
    }

    /** With a price. */
    public void market(Player p, long price, boolean full) {
        ItemStack hand = hand(p);
        long most = Math.min(1_000_000_000_000L, plugin.getConfig().getLong("max-price", 1_000_000_000));
        if (hand == null) {
            return;
        }
        if (price < 1 || price > most) {
            say(p, "price", "max", plugin.money(most));
            return;
        }
        Terms t = terms(p, hand, 0);
        boolean title = plugin.goods().isTitle(hand);
        plugin.desk().sell(p.getUniqueId(), new Desk.Draft(false, full || title, price, 0, t.seconds, t.keep, plugin.limits().lots(p)), plugin.goods().isPebble(hand) ? hand.getAmount() : 0);
    }

    /** For bids. @param seconds 0 = as long as usual */
    public void bids(Player p, long start, long step, long seconds) {
        ItemStack hand = hand(p);
        if (hand == null) {
            return;
        }
        Terms t = terms(p, hand, seconds);
        if (plugin.goods().isPebble(hand)) {
            say(p, "pebble-bids");
        } else if (start < 1 || start > t.maxStart) {
            say(p, "start", "max", plugin.money(t.maxStart));
        } else if (step < 1 || step > t.maxStep) {
            say(p, "step", "max", plugin.money(t.maxStep));
        } else if (!t.timeFits) {
            say(p, "time", "min", plugin.left(plugin.getConfig().getLong("bids.shortest-minutes", 60) * 60_000), "max", plugin.left(plugin.limits().seconds(p) * 1000));
        } else {
            plugin.desk().sell(p.getUniqueId(), new Desk.Draft(true, true, start, step, t.seconds, t.keep, plugin.limits().lots(p)), 0);
        }
    }
}
