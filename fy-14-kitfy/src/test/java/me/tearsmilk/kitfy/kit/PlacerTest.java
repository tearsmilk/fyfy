package me.tearsmilk.kitfy.kit;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Items without names; a server as small as they need it. */
public class PlacerTest {

    @BeforeClass
    public static void server() {
        if (Bukkit.getServer() != null) {
            return;
        }
        Object items = Proxy.newProxyInstance(PlacerTest.class.getClassLoader(), new Class<?>[] {ItemFactory.class}, (p, m, a) -> m.getName().equals("equals") ? a[0] == null : null);
        Bukkit.setServer((Server) Proxy.newProxyInstance(PlacerTest.class.getClassLoader(), new Class<?>[] {Server.class}, (p, m, a) ->
                m.getName().equals("getLogger") ? Logger.getAnonymousLogger() : m.getName().equals("getItemFactory") ? items : m.getReturnType() == String.class ? "test" : null));
    }

    private static ItemStack[] full(int free) {
        ItemStack[] out = new ItemStack[41];
        for (int i = free; i < 36; i++) {
            out[i] = new ItemStack(Material.DIRT, 64);
        }
        return out;
    }

    private static List<ItemStack> kit() {
        return new ArrayList<>(Arrays.asList(new ItemStack(Material.IRON_HELMET), new ItemStack(Material.APPLE, 20), new ItemStack(Material.STONE_SWORD)));
    }

    @Test
    public void howMuchIsMissing() {
        List<Integer> slots = Arrays.asList(39, 0, -1);
        assertEquals(0, Placer.all(full(2), kit(), slots, true));
        assertEquals(1, Placer.all(full(1), kit(), slots, true));
        assertEquals("the helmet needs a place of its own", 2, Placer.all(full(1), kit(), slots, false));
        ItemStack[] worn = full(2);
        worn[39] = new ItemStack(Material.GOLDEN_HELMET);
        assertEquals(1, Placer.all(worn, kit(), slots, true));
        ItemStack[] some = full(1);
        some[20] = new ItemStack(Material.APPLE, 44);
        assertEquals("its own place first", 1, Placer.all(some.clone(), kit(), slots, true));
        assertEquals("20 apples go onto 44", 0, Placer.all(some, kit(), Placer.tight(slots), true));
        assertEquals(64, some[20].getAmount());
        assertEquals(Material.STONE_SWORD, some[0].getType());
        assertEquals(Material.IRON_HELMET, some[39].getType());
        some = full(0);
        some[20] = new ItemStack(Material.APPLE, 45);
        assertEquals("one apple is left over", 2, Placer.all(some, kit(), slots, true));
    }

    @Test
    public void whatIsLeftOverSharesPlaces() {
        List<ItemStack> apples = Arrays.asList(new ItemStack(Material.APPLE, 40), new ItemStack(Material.APPLE, 40), new ItemStack(Material.APPLE, 40));
        assertEquals("120 apples are two stacks", 2, Placer.all(full(0), apples, Arrays.asList(-1, -1, -1), true));
    }

    @Test
    public void everythingAtItsPlace() {
        ItemStack[] places = new ItemStack[41];
        places[0] = new ItemStack(Material.DIRT);
        assertEquals(0, Placer.all(places, kit(), Arrays.asList(39, 5, 0), true));
        assertEquals(Material.IRON_HELMET, places[39].getType());
        assertEquals(20, places[5].getAmount());
        assertEquals("its place was taken", Material.STONE_SWORD, places[1].getType());
        assertNull(places[2]);
    }
}
