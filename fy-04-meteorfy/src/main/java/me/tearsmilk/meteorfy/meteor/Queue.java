package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.util.SafeFile;
import me.tearsmilk.meteorfy.util.YamlFiles;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Ordered summons, queue.yml. An order leaves the file only when its meteorite lands or it is cancelled. */
public final class Queue {

    public enum Result { ADDED, FULL, PLAYER_LIMIT, NOT_PAID, NOT_SAVED }

    private final MeteorFyPlugin plugin;
    private final File file;
    private final List<Order> orders = new ArrayList<>();

    public Queue(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "queue.yml");
        for (Map<?, ?> m : YamlFiles.load(file, plugin.getLogger()).getMapList("orders")) {
            try {
                Object player = m.get("player");
                orders.add(new Order(String.valueOf(m.get("id")), String.valueOf(m.get("type")),
                        player == null ? null : UUID.fromString(player.toString()), String.valueOf(m.get("name")),
                        m.get("paid") instanceof Number ? ((Number) m.get("paid")).doubleValue() : 0, String.valueOf(m.get("currency"))));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("queue.yml: skipped a bad order " + m);
            }
        }
    }

    public static Order order(String type, UUID player, String name, double paid, String currency) {
        return new Order(UUID.randomUUID().toString().substring(0, 8), type, player, name, paid, currency);
    }

    /**
     * Accept an order. Payment is asked only when there is a place for it, under the same
     * lock, so neither money without an order nor an order without money is possible.
     *
     * @param limits  whether the size limits apply (they do not for the admin)
     * @param payment takes the money; not called when the order is refused
     * @param refund  gives it back when the order could not be written to the disk
     */
    public synchronized Result add(Order o, boolean limits, BooleanSupplier payment, Runnable refund) {
        if (limits) {
            if (orders.size() >= plugin.getConfig().getInt("queue.max-size", 10)) {
                return Result.FULL;
            }
            int max = plugin.getConfig().getInt("queue.max-per-player", 2);
            if (max > 0 && o.player != null && orders.stream().filter(x -> o.player.equals(x.player)).count() >= max) {
                return Result.PLAYER_LIMIT;
            }
        }
        if (!payment.getAsBoolean()) {
            return Result.NOT_PAID;
        }
        orders.add(o);
        if (!save()) {
            orders.remove(o);
            refund.run();
            return Result.NOT_SAVED;
        }
        return Result.ADDED;
    }

    public synchronized Order peek() {
        return orders.isEmpty() ? null : orders.get(0);
    }

    public synchronized List<Order> list() {
        return new ArrayList<>(orders);
    }

    /** The meteorite has landed: the order is done. */
    public synchronized void done(Order o) {
        if (orders.removeIf(x -> x.id.equals(o.id))) {
            save();
        }
    }

    /** Put an order back in front, for a meteorite nobody had time to touch. */
    public synchronized void giveBack(Order o) {
        if (orders.stream().noneMatch(x -> x.id.equals(o.id))) {
            orders.add(0, o);
            save();
        }
    }

    /** Remove an order and return the money. @return false when it was not in the queue any more */
    public boolean cancel(Order o) {
        synchronized (this) {
            if (!orders.removeIf(x -> x.id.equals(o.id))) {
                return false;
            }
            save();
        }
        if (o.paid > 0 && o.player != null) {
            Economy economy = plugin.economy().resolve(o.currency);
            if (economy != null && economy.deposit(Bukkit.getOfflinePlayer(o.player), o.paid)) {
                plugin.economy().builtIn().save();
                plugin.getLogger().info("Order " + o.type + " of " + o.name + " cancelled, returned " + o.paid + " (" + o.currency + ")");
                tell(o, "queue.returned", plugin.purchases().money(economy, o.paid));
            } else {
                plugin.getLogger().severe("Order " + o.type + " of " + o.name + " cancelled, but " + o.paid + " (" + o.currency
                        + ") could not be returned. Give it back by hand.");
                tell(o, "queue.not-returned", plugin.purchases().money(economy, o.paid));
            }
        }
        return true;
    }

    /** The player has a new id: his orders, also the one that is falling or lies on the ground. */
    public synchronized boolean move(UUID from, UUID to) {
        List<Order> all = new ArrayList<>(orders);
        Meteor m = plugin.meteors().current();
        if (m != null && m.order != null) {
            all.add(m.order);
        }
        boolean found = false;
        for (Order o : all) {
            if (from.equals(o.player)) {
                o.player = to;
                found = true;
            }
        }
        if (found) {
            save();
        }
        return found;
    }

    /** Write to the buyer if he is online. */
    public void tell(Order o, String path, String money) {
        Player p = o.player == null ? null : Bukkit.getPlayer(o.player);
        if (p != null) {
            MeteorType t = plugin.types().get(o.type);
            plugin.messages().send(p, path, "type", t == null ? o.type : t.name, "price", money);
        }
    }

    private boolean save() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Order o : orders) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", o.id);
            m.put("type", o.type);
            if (o.player != null) {
                m.put("player", o.player.toString());
            }
            m.put("name", o.name);
            m.put("paid", o.paid);
            m.put("currency", o.currency);
            out.add(m);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("orders", out);
        try {
            SafeFile.write(file, yaml.saveToString());
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save queue.yml: " + e.getMessage());
            return false;
        }
    }
}
