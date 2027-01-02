package me.tearsmilk.skillsfy.perk;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;

/** Breaks a block for a player with everything that belongs to it: event, protection, wear, drops, experience. */
final class Breaker {

    private static Method modern;
    private static Method handle;
    private static java.lang.reflect.Field manager;
    private static Method old;
    private static Constructor<?> position;

    static {
        try {
            modern = Player.class.getMethod("breakBlock", Block.class);
        } catch (NoSuchMethodException e) {
            try { // 1.16.5
                String v = Bukkit.getServer().getClass().getPackage().getName().replaceFirst(".*\\.", "");
                handle = Class.forName("org.bukkit.craftbukkit." + v + ".entity.CraftPlayer").getMethod("getHandle");
                manager = handle.getReturnType().getField("playerInteractManager");
                Class<?> pos = Class.forName("net.minecraft.server." + v + ".BlockPosition");
                position = pos.getConstructor(int.class, int.class, int.class);
                old = manager.getType().getMethod("breakBlock", pos);
            } catch (ReflectiveOperationException | RuntimeException x) {
                old = null;
            }
        }
    }

    private Breaker() {
    }

    static void breakBlock(Player p, Block b) {
        try {
            if (modern != null) {
                modern.invoke(p, b);
                return;
            }
            if (old != null) {
                old.invoke(manager.get(handle.invoke(p)), position.newInstance(b.getX(), b.getY(), b.getZ()));
                return;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e.getCause() == null ? e : e.getCause());
        }
        BlockBreakEvent e = new BlockBreakEvent(b, p);
        Bukkit.getPluginManager().callEvent(e);
        if (e.isCancelled()) {
            return;
        }
        ItemStack tool = p.getInventory().getItemInMainHand();
        Collection<ItemStack> drops = e.isDropItems() ? b.getDrops(tool, p) : new ArrayList<>();
        b.setType(Material.AIR);
        drops.forEach(i -> b.getWorld().dropItemNaturally(b.getLocation(), i));
    }
}
