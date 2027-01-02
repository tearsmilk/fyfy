package me.tearsmilk.skillsfy.reward;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Claim;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.item.SavedItems;
import me.tearsmilk.skillsfy.item.SkillItems;
import me.tearsmilk.skillsfy.util.ItemCodec;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Items that wait for a player until he has room. */
public final class Claims {

    /** An item by its name, made when it is taken: its plugin was not ready yet. */
    private static final String LINE = "line:";

    private final SkillsFyPlugin plugin;
    private final SavedItems saved;
    private final SkillItems own;

    public Claims(SkillsFyPlugin plugin, SavedItems saved, SkillItems own) {
        this.plugin = plugin;
        this.saved = saved;
        this.own = own;
    }

    /** Part of an edit. @param line of rewards.yml or shop.yml */
    public void add(Data d, String line, String reason) {
        ItemStack item;
        try {
            item = saved.make(new SavedItems.Line(line), own);
        } catch (IllegalArgumentException e) {
            item = null;
        }
        if (item == null) {
            d.claims.add(new Claim(id(), LINE + line, reason, System.currentTimeMillis()));
            return;
        }
        for (ItemStack part : split(item)) { // the game cannot store more than a stack in one
            d.claims.add(new Claim(id(), ItemCodec.write(part), reason, System.currentTimeMillis()));
        }
    }

    private static String id() {
        return UUID.randomUUID().toString().substring(0, 13);
    }

    /** null when it cannot be made on this server now */
    public ItemStack item(Claim claim) {
        if (!claim.item.startsWith(LINE)) {
            return ItemCodec.read(claim.item);
        }
        try {
            return saved.make(new SavedItems.Line(claim.item.substring(LINE.length())), own);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Takes one claim or all that fit.
     * @param id null = all
     * @return how many he got
     */
    public int take(Player p, String id) {
        if (p.isDead()) {
            return 0; // his inventory is thrown away when he comes back
        }
        Inventory room = Bukkit.createInventory(null, 36); // a copy to see what fits
        ItemStack[] now = p.getInventory().getStorageContents();
        for (int i = 0; i < 36; i++) {
            room.setItem(i, now[i] == null ? null : now[i].clone());
        }
        List<Claim> taken = new ArrayList<>();
        List<ItemStack> items = new ArrayList<>();
        for (Claim c : plugin.data().get(p).view().claims) {
            ItemStack item = id == null || id.equals(c.id) ? item(c) : null;
            if (item == null) {
                continue;
            }
            ItemStack[] before = copy(room);
            if (room.addItem(split(item)).isEmpty()) {
                taken.add(c);
                items.add(item);
            } else {
                room.setContents(before);
            }
        }
        if (taken.isEmpty() || !plugin.data().bound(p, d -> d.claims.containsAll(taken) && d.claims.removeAll(taken), () -> {
            for (ItemStack i : items) {
                p.getInventory().addItem(split(i)).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
            }
        })) {
            return 0;
        }
        return taken.size();
    }

    private static ItemStack[] copy(Inventory from) {
        ItemStack[] c = from.getContents();
        for (int i = 0; i < c.length; i++) {
            c[i] = c[i] == null ? null : c[i].clone();
        }
        return c;
    }

    /** Never more in one than the game allows. */
    private static ItemStack[] split(ItemStack item) {
        List<ItemStack> out = new ArrayList<>();
        int max = Math.max(1, item.getMaxStackSize());
        for (int left = item.getAmount(); left > 0; left -= max) {
            ItemStack part = item.clone();
            part.setAmount(Math.min(max, left));
            out.add(part);
        }
        return out.toArray(new ItemStack[0]);
    }
}
