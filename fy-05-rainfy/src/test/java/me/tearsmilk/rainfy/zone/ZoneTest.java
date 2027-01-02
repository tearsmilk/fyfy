package me.tearsmilk.rainfy.zone;

import org.bukkit.Location;
import org.bukkit.World;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ZoneTest {

    private final World world = world("World");
    private final World other = world("other");

    private static World world(String name) {
        return (World) Proxy.newProxyInstance(ZoneTest.class.getClassLoader(), new Class<?>[] {World.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getName": return name;
                case "equals": return proxy == args[0];
                case "hashCode": return name.hashCode();
                default: return null;
            }
        });
    }

    @Test
    public void cuboidTakesCornersInAnyOrderAndWholeBlocks() {
        Zone z = new Zone.Cuboid("a", "a", "World", new int[] {5, 80, -3}, new int[] {-2, 60, 4});
        assertTrue(z.contains(new Location(world, -2, 60, -3)));
        assertTrue(z.contains(new Location(world, 5.99, 80.9, 4.99)));
        assertFalse(z.contains(new Location(world, 6, 70, 0)));
        assertFalse(z.contains(new Location(world, -2.01, 70, 0)));
        assertFalse(z.contains(new Location(world, 0, 81, 0)));
        assertFalse(z.contains(new Location(other, 0, 70, 0)));
        assertFalse(z.contains(new Location(null, 0, 70, 0)));
    }

    @Test
    public void radiusHasNoHeight() {
        Zone z = new Zone.Radius("a", "a", "World", 100.5, -50.5, 10);
        assertTrue(z.contains(new Location(world, 110.5, -60, -50.5)));
        assertTrue(z.contains(new Location(world, 100.5, 300, -40.5)));
        assertFalse(z.contains(new Location(world, 108.5, 70, -42.4)));
        assertFalse(z.contains(new Location(other, 100.5, 70, -50.5)));
    }

    /** The server finds a world in any letter case, so must the zones. */
    @Test
    public void worldNamesIgnoreCase() {
        assertTrue(new Zone.WholeWorld("world:world", "w", "world").contains(new Location(world, 0, 0, 0)));
        assertFalse(new Zone.WholeWorld("world:world", "w", "world").contains(new Location(other, 0, 0, 0)));
        Zone global = new Zone.Global("g", Collections.singleton("world"));
        assertFalse(global.contains(new Location(world, 0, 0, 0)));
        assertTrue(global.contains(new Location(other, 0, 0, 0)));
    }

    @Test
    public void idsOfOwnZones() {
        assertTrue(Zones.validId("arena_1-a"));
        for (String bad : new String[] {"global", "all", "region:a", "a b", "a.b", "", "-/-"}) {
            assertFalse(bad, Zones.validId(bad));
        }
    }
}
