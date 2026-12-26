package me.tearsmilk.startyfy.worlds;

import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;

/** Everything a player has with him, as a text. On his thread. */
final class Things {

    private Things() {}

    static YamlConfiguration of(Player p, GameMode mode) {
        YamlConfiguration y = new YamlConfiguration();
        items(y, "items", p.getInventory().getContents()); // with armour and the other hand
        items(y, "ender", p.getEnderChest().getContents());
        y.set("slot", p.getInventory().getHeldItemSlot());
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("saturation", (double) p.getSaturation());
        y.set("exhaustion", (double) p.getExhaustion());
        y.set("level", p.getLevel());
        y.set("xp", (double) p.getExp());
        y.set("total-xp", p.getTotalExperience());
        y.set("air", p.getRemainingAir());
        y.set("fire", p.getFireTicks());
        y.set("mode", mode.name());
        y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        return y;
    }

    private static void items(YamlConfiguration y, String key, ItemStack[] all) {
        y.set(key + ".size", all.length);
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null && !all[i].getType().isAir()) {
                y.set(key + "." + i, all[i]);
            }
        }
    }

    /** Reads everything before the first change: a thing that cannot be read must not cost the others. */
    static Runnable to(Player p, YamlConfiguration y) {
        ItemStack[] items = items(y, "items", p.getInventory().getContents().length);
        ItemStack[] ender = items(y, "ender", p.getEnderChest().getSize());
        List<PotionEffect> effects = new ArrayList<>();
        if (y.isList("effects")) {
            for (Object o : y.getList("effects")) {
                if (o instanceof PotionEffect) {
                    effects.add((PotionEffect) o);
                }
            }
        }
        GameMode mode = y.isString("mode") ? GameMode.valueOf(y.getString("mode")) : org.bukkit.Bukkit.getDefaultGameMode();
        return () -> {
            for (PotionEffect e : p.getActivePotionEffects()) {
                p.removePotionEffect(e.getType());
            }
            p.getInventory().setContents(items);
            p.getEnderChest().setContents(ender);
            p.getInventory().setHeldItemSlot(y.getInt("slot", 0));
            p.setGameMode(mode);
            p.addPotionEffects(effects);
            double most = me.tearsmilk.startyfy.util.Compat.attribute(p, "max_health");
            p.setHealth(Math.max(0.5, Math.min(y.getDouble("health", most <= 0 ? 20 : most), most <= 0 ? 20 : most)));
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation", 5));
            p.setExhaustion((float) y.getDouble("exhaustion", 0));
            p.setTotalExperience(y.getInt("total-xp", 0));
            p.setLevel(y.getInt("level", 0));
            p.setExp((float) Math.max(0, Math.min(1, y.getDouble("xp", 0))));
            p.setRemainingAir(y.getInt("air", p.getMaximumAir()));
            p.setFireTicks(Math.max(0, y.getInt("fire", 0)));
            p.setFallDistance(0);
        };
    }

    private static ItemStack[] items(YamlConfiguration y, String key, int size) {
        ItemStack[] out = new ItemStack[size];
        if (y.isConfigurationSection(key)) {
            for (String k : y.getConfigurationSection(key).getKeys(false)) {
                if (!k.equals("size")) {
                    ItemStack item = y.getItemStack(key + "." + k);
                    int slot = Integer.parseInt(k);
                    if (item == null || slot >= size) {
                        throw new IllegalArgumentException(key + "." + k + " cannot be read");
                    }
                    out[slot] = item;
                }
            }
        }
        return out;
    }
}
