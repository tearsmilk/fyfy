package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.eruption.Arc;
import me.tearsmilk.eventyfy.terrain.Land;
import me.tearsmilk.eventyfy.terrain.Plan;
import me.tearsmilk.eventyfy.terrain.Role;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import me.tearsmilk.eventyfy.terrain.TreeSpec;
import me.tearsmilk.eventyfy.util.Params;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ThrowTest {

    private static final Land FLAT = new Land() {
        @Override
        public int ground(int x, int z) {
            return 0;
        }

        @Override
        public int top(int x, int z) {
            return 0;
        }

        @Override
        public Kind at(int x, int y, int z) {
            return y <= 0 ? Kind.SOLID : Kind.AIR;
        }
    };

    private static long key(int x, int y, int z) {
        return (x + 512L) << 40 | (y + 512L) << 20 | z + 512L;
    }

    /** Every tree of the jar in three sizes: the pictures reach nearly every place without touching anything. */
    @Test
    public void theWaysAreFree() {
        ConfigurationSection trees = YamlConfiguration.loadConfiguration(new File("src/main/resources/trees.yml")).getConfigurationSection("trees");
        StringBuilder seen = new StringBuilder();
        boolean good = true;
        for (String id : trees.getKeys(false)) {
            TerrainSpec spec = TreeSpec.read(new Params(trees.getConfigurationSection(id + ".mountain"), id, new Problems("ru_ru")));
            for (double scale : new double[] {1, 0.75, 0.5}) {
                Plan p = spec.scaled(scale).plan(FLAT, 5);
                Set<Long> solid = new HashSet<>();
                for (int i = 0; i < p.count; i++) {
                    Role r = Role.values()[p.role[i]];
                    String block = p.palette.get(p.block[i]);
                    if (r != Role.GIFT && r != Role.CLEAR && !block.matches("(?i)(minecraft:)?(air|snow(\\[.*)?|.*carpet.*)")) {
                        solid.add(key(p.x[i], p.y[i], p.z[i]));
                    }
                }
                Throw t = new Throw((x, y, z) -> y <= 0 || solid.contains(key(x, y, z)));
                int free = 0;
                double rest = 0;
                double high = 0;
                for (int[] s : p.spots.subList(1, p.spots.size())) {
                    Arc a = t.find(0.5, 0.5, p.vents.get(0)[1], p.star[1], s[0] + 0.5, s[1], s[2] + 0.5);
                    assertEquals(s[0] + 0.5, a.x(a.ticks), 1e-6);
                    assertEquals(s[2] + 0.5, a.z(a.ticks), 1e-6);
                    int f = t.free(a);
                    free += f >= a.ticks - Throw.END ? 1 : 0;
                    rest += f >= a.ticks - Throw.END ? 0 : 1 - f / (double) a.ticks;
                    high += (a.y - s[1]) / p.star[1];
                }
                int n = p.spots.size() - 1;
                seen.append(String.format("%n%s x%.2f: %d of %d free, the others miss %.2f in all, start at %.2f of the height", id, scale, free, n, rest, high / n));
                good &= free >= (scale == 1 ? 0.9 : 0.85) * n;
            }
        }
        assertTrue(seen.toString(), good);
    }
}
