package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.axe.Box;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PortalLogicTest {

    private final Map<String, Links.Side> all = new LinkedHashMap<>();
    private final Set<String> server = new HashSet<>();
    private final Links links = new Links();
    private final Links.Worlds view = new Links.Worlds() {
        @Override
        public Links.Side side(String name) {
            return all.get(name);
        }

        @Override
        public boolean server(String name) {
            return server.contains(name);
        }

        @Override
        public Iterable<String> names() {
            return all.keySet();
        }
    };

    {
        for (String n : new String[] {"world", "farm", "mine"}) {
            all.put(n, Links.Side.NORMAL);
            all.put(n + "_nether", Links.Side.NETHER);
        }
        all.put("world_the_end", Links.Side.END);
        all.put("farm_the_end", Links.Side.END);
        all.put("hell", Links.Side.NETHER);
        all.put("lonely", Links.Side.NORMAL);
        server.add("world");
        server.add("world_nether");
        server.add("world_the_end");
    }

    @Test
    public void everyWorldHasItsOwnNetherAndEnd() {
        assertEquals("farm_nether", links.target(view, "farm", false));
        assertEquals("farm", links.target(view, "farm_nether", false));
        assertEquals("farm_the_end", links.target(view, "farm", true));
        assertEquals("farm", links.target(view, "farm_the_end", true));
        assertEquals("the end of the world it belongs to", "farm_the_end", links.target(view, "farm_nether", true));
    }

    @Test
    public void theServerKeepsItsOwnWays() {
        for (String n : new String[] {"world", "world_nether"}) {
            assertNull(links.target(view, n, false));
        }
        assertNull(links.target(view, "world", true));
        assertNull(links.target(view, "world_the_end", true));
        assertNull("no pair", links.target(view, "lonely", false));
        assertNull("belongs to nobody", links.target(view, "hell", false));
        assertNull("a nether portal in an end", links.target(view, "farm_the_end", false));
        assertNull(links.target(view, "gone", false));
    }

    @Test
    public void whatTheOwnerSaysCountsFirst() {
        links.set("lonely", Links.Side.NETHER, "hell");
        assertEquals("hell", links.target(view, "lonely", false));
        assertEquals("lonely", links.target(view, "hell", false));
        links.set("lonely", Links.Side.NETHER, "farm_nether"); // two worlds share one: the way back is that of the linked one
        assertEquals("lonely", links.target(view, "farm_nether", false));
        links.set("farm", Links.Side.NETHER, Links.NONE);
        assertEquals(Links.NONE, links.target(view, "farm", false));
        assertEquals("its end stays", "farm_the_end", links.target(view, "farm", true));
        links.set("farm", Links.Side.NETHER, null);
        assertTrue(!links.all().containsKey("farm"));
        links.set("world", Links.Side.NETHER, "hell");
        assertEquals("hell", links.target(view, "world", false));
        assertNull("nobody has it now", links.target(view, "world_nether", false));
    }

    @Test
    public void coordinates() {
        assertEquals(100, Links.scale(800, Links.Side.NETHER, 8, 0, 6e7), 0);
        assertEquals(-800, Links.scale(-100, Links.Side.NORMAL, 8, 0, 6e7), 0);
        assertEquals("inside of the border", 234, Links.scale(1000, Links.Side.NORMAL, 8, 0, 500), 0);
        assertEquals(1000 - 234, Links.scale(-9000, Links.Side.NORMAL, 8, 1000, 500), 0);
        assertEquals("a tiny border", 7, Links.scale(100, Links.Side.NORMAL, 8, 7, 10), 0);
    }

    /** Rows from above, x to the right, standing at z = 0. # is wall, . free, anything else neither. */
    private static Frame.Ground picture(boolean alongX, String... rows) {
        return new Frame.Ground() {
            private char at(int x, int y, int z) {
                int across = alongX ? x : z;
                int row = rows.length - 1 - y;
                return (alongX ? z : x) != 0 || row < 0 || row >= rows.length || across < 0 || across >= rows[row].length() ? ' ' : rows[row].charAt(across);
            }

            @Override
            public boolean wall(int x, int y, int z) {
                return at(x, y, z) == '#';
            }

            @Override
            public boolean free(int x, int y, int z) {
                return at(x, y, z) == '.';
            }
        };
    }

    @Test
    public void framesAreFound() {
        String[] rows = {" ## ", "#..#", "#..#", "#..#", " ## "};
        for (boolean x : new boolean[] {true, false}) {
            for (int y = 1; y <= 3; y++) {
                for (int i = 1; i <= 2; i++) {
                    Frame f = Frame.find(picture(x, rows), x ? i : 0, y, x ? 0 : i, 2, 3);
                    assertNotNull(f);
                    assertEquals(x, f.alongX);
                    assertEquals(x ? new Box(1, 1, 0, 2, 3, 0) : new Box(0, 1, 1, 0, 3, 2), f.inside);
                }
            }
        }
    }

    @Test
    public void brokenFramesAreNot() {
        assertNull("a hole in the side", Frame.find(picture(true, "####", "#..#", "#...", "#..#", "####"), 1, 1, 0, 2, 3));
        assertNull("no roof", Frame.find(picture(true, "#..#", "#..#", "#..#", "####"), 1, 1, 0, 2, 3));
        assertNull("half a roof", Frame.find(picture(true, "##.#", "#..#", "#..#", "#..#", "####"), 1, 1, 0, 2, 3));
        assertNull("too narrow", Frame.find(picture(true, "###", "#.#", "#.#", "#.#", "###"), 1, 1, 0, 2, 3));
        assertNotNull("wide enough for a portal of the owner", Frame.find(picture(true, "###", "#.#", "#.#", "#.#", "###"), 1, 1, 0, 1, 2));
        assertNull("too low", Frame.find(picture(true, "####", "#..#", "#..#", "####"), 1, 1, 0, 2, 3));
        assertNull("something inside", Frame.find(picture(true, "####", "#..#", "#.x#", "#..#", "####"), 1, 1, 0, 2, 3));
        assertNull("open land", Frame.find(new Frame.Ground() {
            @Override
            public boolean wall(int x, int y, int z) {
                return y < 0;
            }

            @Override
            public boolean free(int x, int y, int z) {
                return y >= 0;
            }
        }, 5, 3, 5, 2, 3));
    }

    @Test
    public void aPortalInTheFile() throws Exception {
        Portal p = new Portal("shop", "world", new Box(5, 70, -3, 7, 66, -3), "place world;1.500;64.000;2.500;90.0;0.0", true, 12.5, 30, "flame");
        YamlConfiguration y = new YamlConfiguration();
        p.write(y.createSection("portals.shop"));
        YamlConfiguration z = new YamlConfiguration();
        z.loadFromString(y.saveToString());
        Portal q = Portal.read("shop", z.getConfigurationSection("portals.shop"));
        assertEquals(p.box, q.box);
        assertEquals("place", q.way());
        assertEquals("world;1.500;64.000;2.500;90.0;0.0", q.goal());
        assertTrue(q.permission && q.price == 12.5 && q.cooldown == 30 && q.look.equals("flame") && q.world.equals("world"));
        z.set("portals.shop.from", "5 seventy 3");
        assertNull(Portal.read("shop", z.getConfigurationSection("portals.shop")));
        z.set("portals.shop.from", "5 70 3");
        z.set("portals.shop.to", "moon");
        assertNull(Portal.read("shop", z.getConfigurationSection("portals.shop")));
        assertNull(Portal.read("shop", null));
    }

    @Test
    public void settingsOfAPortal() {
        Portal p = new Portal("a", "world", new Box(0, 0, 0, 1, 1, 0), "", false, 0, 0, "portal");
        assertEquals("", p.way());
        assertEquals(2.5, p.with("price", "2,5", x -> true).price, 0);
        assertEquals(0, p.with("price", "none", x -> true).price, 0);
        assertNull(p.with("price", "-1", x -> true));
        assertNull(p.with("price", "NaN", x -> true));
        assertNull(p.with("cooldown", "soon", x -> true));
        assertEquals(60, p.with("cooldown", "60", x -> true).cooldown);
        assertTrue(p.with("permission", "ON", x -> true).permission);
        assertNull(p.with("permission", "maybe", x -> true));
        assertNull(p.with("particle", "moon", x -> false));
        assertEquals("none", p.with("particle", "none", x -> false).look);
        assertNull(p.with("colour", "red", x -> true));
        assertEquals("world farm", p.to("world farm").to);
    }
}
