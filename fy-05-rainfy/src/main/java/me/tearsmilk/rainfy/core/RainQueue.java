package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.util.YamlFiles;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Ordered rains, first come first served. Safe from any thread; every change is written to disk at once. */
public final class RainQueue {

    public enum Result { ACCEPTED, FULL, NOT_PAID, NOT_SAVED }

    private final RainFyPlugin plugin;
    private final File file;
    private final List<QueuedRain> list = new ArrayList<>();
    /** Orders that are gone, but whose money could not be returned yet. */
    private final List<QueuedRain> owed = new ArrayList<>();

    public RainQueue(RainFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "queue.yml");
        YamlConfiguration yaml = YamlFiles.load(file, plugin.getLogger());
        read(yaml, "queue", list);
        read(yaml, "refunds", owed);
    }

    private void read(YamlConfiguration yaml, String key, List<QueuedRain> to) {
        for (Map<?, ?> m : yaml.getMapList(key)) {
            if (m.get("rain") != null) {
                Object buyer = m.get("buyer");
                UUID id = null;
                try {
                    id = buyer == null ? null : UUID.fromString(String.valueOf(buyer));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("queue.yml: bad buyer id " + buyer);
                }
                to.add(new QueuedRain(String.valueOf(m.get("rain")), text(m.get("zone")), id, text(m.get("buyer-name")),
                        m.get("price") instanceof Number ? ((Number) m.get("price")).doubleValue() : 0, text(m.get("currency"))));
            }
        }
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /**
     * Take a place in the queue and only then charge for it.
     *
     * @param pay    called once when there is a place; false means the money was not taken and nothing is added
     * @param refund gives the money back when the paid order could not be written to the disk
     */
    public synchronized Result offer(QueuedRain order, BooleanSupplier pay, Runnable refund) {
        if (full()) {
            return Result.FULL;
        }
        if (!pay.getAsBoolean()) {
            return Result.NOT_PAID;
        }
        list.add(order);
        if (!save() && order.price > 0) {
            list.remove(order);
            refund.run();
            return Result.NOT_SAVED;
        }
        return Result.ACCEPTED;
    }

    public synchronized boolean full() {
        return list.size() >= Math.max(1, plugin.getConfig().getInt("queue.max", 10));
    }

    /** Remember a refund the economy did not accept. */
    public synchronized void owe(QueuedRain order) {
        owed.add(order);
        save();
    }

    public synchronized List<QueuedRain> owed() {
        return new ArrayList<>(owed);
    }

    /** The money has been returned after all. */
    public synchronized void settled(QueuedRain order) {
        owed.remove(order);
        save();
    }

    /** Put an interrupted paid rain back to the front, regardless of the size limit. */
    synchronized void giveBack(QueuedRain order) {
        list.remove(order); // without a countdown it can be cancelled before it left the queue
        list.add(0, order);
        save();
    }

    /** @return a copy, the next one first */
    public synchronized List<QueuedRain> all() {
        return new ArrayList<>(list);
    }

    public synchronized int size() {
        return list.size();
    }

    /** @return whether it was still there */
    public synchronized boolean remove(QueuedRain order) {
        boolean removed = list.remove(order);
        if (removed) {
            save();
        }
        return removed;
    }

    /** An order has fallen to its end or was stopped: it must not come back after a crash. */
    synchronized void finished() {
        save();
    }

    /** The player has a new id: his orders and refunds, also of a rain that is falling. */
    public synchronized boolean move(UUID from, UUID to) {
        List<QueuedRain> all = new ArrayList<>(list);
        all.addAll(owed);
        for (ActiveRain r : plugin.service().active()) {
            if (r.order != null) {
                all.add(r.order);
            }
        }
        boolean found = false;
        for (QueuedRain q : all) {
            if (from.equals(q.buyer)) {
                q.buyer = to;
                found = true;
            }
        }
        if (found) {
            save();
        }
        return found;
    }

    /** @return whether it is on the disk */
    private boolean save() {
        // Orders that are falling now are written too, first: after a crash they are not lost.
        List<QueuedRain> all = new ArrayList<>();
        for (ActiveRain r : plugin.service().active()) {
            if (r.order != null && !list.contains(r.order)) {
                all.add(r.order);
            }
        }
        all.addAll(list);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("queue", maps(all));
        if (!owed.isEmpty()) {
            yaml.set("refunds", maps(owed));
        }
        File tmp = new File(file.getParentFile(), "queue.yml.tmp");
        try {
            yaml.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save queue.yml: " + e.getMessage());
            return false;
        }
    }

    private static List<Map<String, Object>> maps(List<QueuedRain> orders) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (QueuedRain q : orders) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rain", q.rain);
            if (q.zone != null) {
                m.put("zone", q.zone);
            }
            if (q.buyer != null) {
                m.put("buyer", q.buyer.toString());
            }
            if (q.buyerName != null) {
                m.put("buyer-name", q.buyerName);
            }
            if (q.price > 0) {
                m.put("price", q.price);
                m.put("currency", q.currency);
            }
            out.add(m);
        }
        return out;
    }
}
