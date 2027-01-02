package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.core.Hands;
import me.tearsmilk.auctionfy.gui.Goods;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Real inventories. The number and what waits lie in the file of the player, which the server writes together with his inventory. */
final class PlayerHands implements Hands {

    private static final NamespacedKey NUMBER = new NamespacedKey("auctionfy", "number");
    private static final NamespacedKey NONCE = new NamespacedKey("auctionfy", "nonce");
    private static final NamespacedKey THING = new NamespacedKey("auctionfy", "thing");
    private static final NamespacedKey AMOUNT = new NamespacedKey("auctionfy", "amount");

    private final Goods goods;
    /** Those who have come and proved who they are. */
    private final Set<UUID> here = new HashSet<>();
    /** Whose things were changed by the auction, and when. */
    private final Map<UUID, Long> unsaved = new LinkedHashMap<>();

    PlayerHands(Goods goods) {
        this.goods = goods;
    }

    /**
     * Somebody whose things have changed a moment ago and whose file should be written, so that a crash finds nothing to make
     * good. One at a time: writing a file takes a while. Null when there is nobody.
     */
    UUID next(long now) {
        for (Map.Entry<UUID, Long> e : unsaved.entrySet()) {
            Player p = player(e.getKey());
            if (now - e.getValue() > 1000 && p != null && !p.isDead()) {
                unsaved.remove(e.getKey());
                return e.getKey();
            }
        }
        return null;
    }

    void come(UUID who) {
        here.add(who);
    }

    boolean came(UUID who) {
        return here.contains(who);
    }

    void go(UUID who) {
        here.remove(who);
        unsaved.remove(who);
    }

    @Override
    public Object session(UUID who) {
        return here.contains(who) ? Bukkit.getPlayer(who) : null;
    }

    private static Player player(UUID who) {
        return Bukkit.getPlayer(who);
    }

    private static PersistentDataContainer data(UUID who) {
        return player(who).getPersistentDataContainer();
    }

    @Override
    public long number(UUID who) {
        return data(who).getOrDefault(NUMBER, PersistentDataType.LONG, 0L);
    }

    @Override
    public void number(UUID who, long number) {
        data(who).set(NUMBER, PersistentDataType.LONG, number);
        unsaved.put(who, System.currentTimeMillis());
    }

    @Override
    public Limbo limbo(UUID who) {
        PersistentDataContainer d = data(who);
        String nonce = d.get(NONCE, PersistentDataType.STRING);
        return nonce == null ? null : new Limbo(nonce, d.get(THING, PersistentDataType.BYTE_ARRAY), d.getOrDefault(AMOUNT, PersistentDataType.INTEGER, 1));
    }

    @Override
    public Limbo toLimbo(UUID who, String nonce) {
        Player p = player(who);
        ItemStack hand = p.getInventory().getItemInMainHand();
        Limbo l = new Limbo(nonce, Goods.bytes(hand), hand.getAmount());
        p.getInventory().setItemInMainHand(null);
        PersistentDataContainer d = data(who);
        d.set(NONCE, PersistentDataType.STRING, nonce);
        d.set(THING, PersistentDataType.BYTE_ARRAY, l.item());
        d.set(AMOUNT, PersistentDataType.INTEGER, l.amount());
        return l;
    }

    @Override
    public void clearLimbo(UUID who) {
        PersistentDataContainer d = data(who);
        d.remove(NONCE);
        d.remove(THING);
        d.remove(AMOUNT);
    }

    @Override
    public boolean readable(byte[] item) {
        return goods.readable(item);
    }

    @Override
    public boolean fits(UUID who, byte[] item, int amount) {
        if (!readable(item)) {
            return false;
        }
        ItemStack one = goods.item(item);
        int room = 0;
        int most = Math.max(1, one.getMaxStackSize());
        for (ItemStack i : player(who).getInventory().getStorageContents()) {
            room += i == null || i.isEmpty() ? most : i.isSimilar(one) ? Math.max(0, most - i.getAmount()) : 0;
            if (room >= amount) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void add(UUID who, byte[] item, int amount) {
        Player p = player(who);
        ItemStack one = goods.item(item);
        int most = Math.max(1, one.getMaxStackSize());
        for (int left = amount; left > 0; left -= most) {
            p.getInventory().addItem(one.asQuantity(Math.min(most, left))).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
        }
    }

    @Override
    public int remove(UUID who, byte[] item, int amount) {
        ItemStack one = goods.item(item);
        ItemStack[] all = player(who).getInventory().getContents();
        int left = amount;
        for (int i = 0; i < all.length && left > 0; i++) {
            if (all[i] != null && all[i].isSimilar(one)) {
                int n = Math.min(left, all[i].getAmount());
                left -= n;
                player(who).getInventory().setItem(i, n == all[i].getAmount() ? null : all[i].asQuantity(all[i].getAmount() - n));
            }
        }
        return amount - left;
    }
}
