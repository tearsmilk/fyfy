package me.tearsmilk.minesfy.mine;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * What a mine is filled with. Immutable: the editor replaces the whole object, so
 * a running reset on another thread never sees half a change.
 */
public final class MineType {

    public final String id;
    public final String name;
    public final String rarity;
    public final boolean lumber;
    public final String icon;
    /** Below zero: the price of the rarity is used. */
    public final double price;
    public final int minHeight;
    public final int maxHeight;
    public final int spacing;
    public final double density;
    /** Block text from the config to its share. Shares do not have to add up to 100. */
    public final Map<String, Double> blocks;

    private final List<BlockData> data = new ArrayList<>();
    private final double[] cumulative;
    private final Set<Material> materials = EnumSet.noneOf(Material.class);
    private final List<String> unknown = new ArrayList<>();

    public MineType(String id, String name, String rarity, boolean lumber, String icon, double price,
                    int minHeight, int maxHeight, int spacing, double density, Map<String, Double> blocks) {
        this.id = id;
        this.name = name;
        this.rarity = rarity;
        this.lumber = lumber;
        this.icon = icon;
        this.price = price;
        this.minHeight = Math.max(1, Math.min(minHeight, maxHeight));
        this.maxHeight = Math.max(1, Math.max(minHeight, maxHeight));
        this.spacing = Math.max(1, Math.min(16, spacing));
        this.density = Math.max(0D, Math.min(100D, density));
        this.blocks = Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
        List<Double> sums = new ArrayList<>();
        double sum = 0;
        for (Map.Entry<String, Double> e : this.blocks.entrySet()) {
            BlockData d = parse(e.getKey());
            if (d == null) {
                unknown.add(e.getKey());
            } else if (e.getValue() > 0) {
                sum += e.getValue();
                sums.add(sum);
                data.add(d);
                materials.add(d.getMaterial());
            }
        }
        cumulative = new double[sums.size()];
        for (int i = 0; i < cumulative.length; i++) {
            cumulative[i] = sums.get(i);
        }
    }

    /**
     * "diamond_ore", "oak_log[axis=x]" or a list of fallbacks for old versions:
     * "copper_ore|orange_terracotta" takes the first one this server knows.
     */
    public static BlockData parse(String text) {
        for (String option : text.split("\\|")) {
            try {
                BlockData d = Bukkit.createBlockData(option.trim().toLowerCase(java.util.Locale.ROOT));
                if (d.getMaterial().isBlock()) {
                    return d;
                }
            } catch (IllegalArgumentException ignored) {
                // not in this version: try the next one
            }
        }
        return null;
    }

    public boolean usable() {
        return !data.isEmpty();
    }

    public BlockData pick(Random random) {
        double r = random.nextDouble() * cumulative[cumulative.length - 1];
        for (int i = 0; i < cumulative.length; i++) {
            if (r < cumulative[i]) {
                return data.get(i);
            }
        }
        return data.get(data.size() - 1);
    }

    public Set<Material> materials() {
        return Collections.unmodifiableSet(materials);
    }

    public List<String> unknown() {
        return unknown;
    }

    public double sum() {
        double sum = 0;
        for (double v : blocks.values()) {
            sum += Math.max(0D, v);
        }
        return sum;
    }

    public MineType withBlocks(Map<String, Double> next) {
        return new MineType(id, name, rarity, lumber, icon, price, minHeight, maxHeight, spacing, density, next);
    }

    public MineType withName(String next) {
        return new MineType(id, next, rarity, lumber, icon, price, minHeight, maxHeight, spacing, density, blocks);
    }

    public MineType withRarity(String next) {
        return new MineType(id, name, next, lumber, icon, price, minHeight, maxHeight, spacing, density, blocks);
    }

    public MineType withLumber(boolean next) {
        return new MineType(id, name, rarity, next, icon, price, minHeight, maxHeight, spacing, density, blocks);
    }

    public MineType withPrice(double next) {
        return new MineType(id, name, rarity, lumber, icon, next, minHeight, maxHeight, spacing, density, blocks);
    }
}
