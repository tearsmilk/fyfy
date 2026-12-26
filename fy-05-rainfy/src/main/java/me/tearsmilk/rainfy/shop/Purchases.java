package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.QueuedRain;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.core.RainQueue;
import me.tearsmilk.rainfy.core.Rains;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.zone.Zone;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The one place where money is exchanged for rains: own menu, command, other menu plugins. */
public final class Purchases {

    private final RainFyPlugin plugin;
    /** Time of the last purchase, System.nanoTime(). */
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();

    public Purchases(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return plugin.conf().sub("shop").bool("enabled", true);
    }

    /** Rains on sale, as in /rain list. */
    public List<Rain> sold() {
        List<Rain> out = new ArrayList<>();
        for (Rain r : plugin.rains().all()) {
            if (r.sold) {
                out.add(r);
            }
        }
        return out;
    }

    /** Zone texts the buyer may choose from. Empty: the rain falls in default-zone. */
    public List<String> zones(Rain rain) {
        return rain.zones.isEmpty() ? plugin.conf().sub("shop").strings("zones") : rain.zones;
    }

    /** Names of the places where a bought rain will fall. */
    public String place(Rain rain, String zone) {
        List<String> texts = new ArrayList<>();
        if (zone != null) {
            texts.add(zone);
        } else if (zones(rain).isEmpty()) {
            texts.add(plugin.conf().str("default-zone", "global"));
        } else if (rain.zones.isEmpty()) {
            texts.add(zones(rain).get(0));
        } else {
            texts.addAll(rain.zones);
        }
        List<String> names = new ArrayList<>();
        for (String text : texts) {
            Zone z = plugin.zones().resolve(text);
            if (z != null) {
                names.add(z.name);
            }
        }
        return names.isEmpty() ? "-" : String.join(", ", names);
    }

    public double price(Economy economy, Rain rain) {
        return economy != null && economy.whole() ? Math.ceil(rain.price) : rain.price;
    }

    public String price(Rain rain) {
        Economy economy = plugin.economy().resolve(rain.currency);
        return money(economy, price(economy, rain));
    }

    private String money(Economy economy, double price) {
        return price <= 0 ? plugin.messages().plain("shop.free") : plugin.economy().money(economy, price);
    }

    /** Last line of a rain in a menu: how to order it, or what is in the way. */
    public String action(Player player, Rain rain) {
        if (!player.hasPermission("rainfy.buy")) {
            return plugin.messages().plain("shop.action.no-permission");
        }
        int max = perPlayer();
        if (max > 0 && waiting(player.getUniqueId()) >= max) {
            return plugin.messages().plain("shop.action.own-limit").replace("{limit}", String.valueOf(max));
        }
        if (plugin.queue().full()) {
            return plugin.messages().plain("shop.action.queue-full");
        }
        if (rain.price > 0) {
            Economy economy = plugin.economy().resolve(rain.currency);
            if (economy == null) {
                return plugin.messages().plain("shop.action.no-economy");
            }
            double missing = price(economy, rain) - economy.balance(player);
            if (missing > 0) {
                return plugin.messages().plain("shop.action.missing").replace("{missing}", plugin.economy().money(economy, missing));
            }
        }
        return plugin.messages().plain("shop.action.buy");
    }

    private int perPlayer() {
        return plugin.conf().sub("shop").integer("max-per-player", 2);
    }

    /** Orders of the player in the queue. */
    private int waiting(UUID player) {
        int own = 0;
        for (QueuedRain q : plugin.queue().all()) {
            own += player.equals(q.buyer) ? 1 : 0;
        }
        return own;
    }

    /** Why the player cannot order this rain now (a key of the language file), or null when everything is fine. */
    public String problem(Player player, Rain rain, String zone) {
        if (!enabled()) {
            return "shop.closed";
        }
        if (rain == null || !rain.sold) {
            return "shop.not-sold";
        }
        if (!player.hasPermission("rainfy.buy")) {
            return "general.no-permission";
        }
        if (zone != null && !contains(zones(rain), zone)) {
            return "shop.bad-zone";
        }
        if (place(rain, zone).equals("-")) {
            return "shop.no-place";
        }
        if (rain.price > 0) {
            Economy economy = plugin.economy().resolve(rain.currency);
            if (economy == null) {
                return "shop.no-economy";
            }
            if (economy.balance(player) < price(economy, rain)) {
                return "shop.no-money";
            }
        }
        return null;
    }

    private static boolean contains(List<String> zones, String zone) {
        for (String z : zones) {
            if (z.equalsIgnoreCase(zone)) {
                return true;
            }
        }
        return false;
    }

    /** On the player's thread. @param zone one of {@link #zones}, null = the usual place. @return whether it was ordered */
    public boolean buy(Player player, Rain rain, String zone) {
        String problem = problem(player, rain, zone);
        if (problem != null) {
            refuse(player, rain, problem);
            return false;
        }
        Economy economy = plugin.economy().resolve(rain.currency);
        double price = price(economy, rain);
        String where = zone != null || !rain.zones.isEmpty() || zones(rain).isEmpty() ? zone : zones(rain).get(0);
        QueuedRain order = new QueuedRain(rain.id, where, player.getUniqueId(), player.getName(), price, economy == null ? null : economy.id());
        String[] reason = {"shop.failed"};
        // The queue is locked meanwhile: the limits are checked and the money is taken only when there is a place.
        RainQueue.Result result = plugin.queue().offer(order, () -> {
            String limit = limit(player.getUniqueId());
            if (limit != null) {
                reason[0] = limit;
                return false;
            }
            return price <= 0 || economy.withdraw(player, price);
        }, () -> {
            if (!economy.deposit(player, price)) {
                plugin.queue().owe(order);
                plugin.getLogger().warning("Could not return " + describe(order) + " now, trying again every minute");
            }
        });
        if (result != RainQueue.Result.ACCEPTED) {
            refuse(player, rain, result == RainQueue.Result.FULL ? "shop.queue-full" : reason[0]);
            return false;
        }
        last.put(player.getUniqueId(), System.nanoTime());
        save(economy);
        plugin.getLogger().info(player.getName() + " bought " + rain.id + " for " + price + " (" + order.currency + ")");
        plugin.messages().send(player, "shop.bought", "rain", Rains.name(rain), "price", money(economy, price),
                "place", String.valueOf(place(player.getUniqueId())), "zone", place(rain, where));
        return true;
    }

    /** The player has a new id. */
    public void move(UUID from, UUID to) {
        Long before = last.remove(from);
        if (before != null) {
            last.merge(to, before, (a, b) -> a - b > 0 ? a : b);
        }
    }

    private String limit(UUID player) {
        Long before = last.get(player);
        if (before != null && System.nanoTime() - before < cooldown()) {
            return "shop.too-fast";
        }
        int max = perPlayer();
        return max > 0 && waiting(player) >= max ? "shop.own-limit" : null;
    }

    /** Nanoseconds. Never below a second: a double click must not pay twice. */
    private long cooldown() {
        return Math.max(20, plugin.conf().sub("shop").ticks("cooldown", 60)) * 50_000_000L;
    }

    private void refuse(Player player, Rain rain, String problem) {
        Economy economy = rain == null ? null : plugin.economy().resolve(rain.currency);
        Long before = last.get(player.getUniqueId());
        long wait = before == null ? 0 : cooldown() - (System.nanoTime() - before);
        plugin.messages().send(player, problem, "rain", rain == null ? "" : Rains.name(rain), "price", rain == null ? "" : price(rain),
                "balance", economy == null ? "-" : plugin.economy().money(economy, economy.balance(player)),
                "limit", String.valueOf(perPlayer()),
                "seconds", String.valueOf(Math.max(1, (wait + 999_999_999L) / 1_000_000_000L)));
        if (problem.equals("shop.no-economy")) {
            plugin.getLogger().warning("Rain " + rain.id + ": currency '" + rain.currency + "' is not available, nothing was sold");
        }
    }

    /** Place of the player's last order in the queue, 1 = next, 0 = none. */
    public int place(UUID player) {
        List<QueuedRain> all = plugin.queue().all();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (player.equals(all.get(i).buyer)) {
                return i + 1;
            }
        }
        return 0;
    }

    /**
     * An order that was removed from the queue and will never fall. Does nothing for free ones.
     * When the economy does not take the money now, the refund is kept in queue.yml and tried again.
     */
    public void refund(QueuedRain order) {
        if (order.buyer != null && order.price > 0 && !giveBack(order)) {
            plugin.queue().owe(order);
            plugin.getLogger().warning("Could not return " + describe(order) + " now, trying again every minute");
        }
    }

    /** Main (global) thread, every minute. */
    public void retryRefunds() {
        for (QueuedRain order : plugin.queue().owed()) {
            if (giveBack(order)) {
                plugin.queue().settled(order);
            }
        }
    }

    private static String describe(QueuedRain order) {
        return order.price + " (" + order.currency + ") to " + order.buyerName + " for " + order.rain;
    }

    private boolean giveBack(QueuedRain order) {
        Economy economy = plugin.economy().resolve(order.currency);
        OfflinePlayer buyer = Bukkit.getOfflinePlayer(order.buyer);
        if (economy == null || !economy.deposit(buyer, order.price)) {
            return false;
        }
        save(economy);
        plugin.getLogger().info("Returned " + describe(order));
        Player online = Bukkit.getPlayer(order.buyer);
        if (online != null) {
            Rain rain = plugin.rains().get(order.rain);
            plugin.messages().send(online, "shop.refunded", "rain", rain == null ? order.rain : Rains.name(rain),
                    "price", plugin.economy().money(economy, order.price));
        }
        return true;
    }

    /** Orders that cannot fall now because their rain or place does not exist. */
    void reportStuck() {
        for (QueuedRain q : plugin.queue().all()) {
            if (stuck(q)) {
                plugin.getLogger().warning("queue: " + q.rain + (q.zone == null ? "" : " in " + q.zone) + " ordered by " + q.buyerName
                        + " waits, its rain or zone does not exist. /rain queue remove returns the money");
            }
        }
    }

    public boolean stuck(QueuedRain order) {
        Rain rain = plugin.rains().get(order.rain);
        return rain == null || (order.zone == null ? place(rain, null).equals("-") : plugin.zones().resolve(order.zone) == null);
    }

    /** queue.yml is written at once, so the balances must be too: a crash between them would give a free rain. */
    private void save(Economy economy) {
        if (economy == plugin.economy().builtIn()) {
            plugin.economy().builtIn().save();
        }
    }
}
