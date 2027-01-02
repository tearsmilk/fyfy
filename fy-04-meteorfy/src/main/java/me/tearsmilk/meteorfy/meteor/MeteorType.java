package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.util.Weighted;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/** One kind of meteorite from types.yml. */
public final class MeteorType {

    public final String id;
    public String name;
    public List<String> description = new ArrayList<>();
    public Rarity rarity = Rarity.COMMON;
    public double weight = 1;
    /** Half of the size in blocks, before the shape changes it. */
    public int size = 3;
    /** Shapes to choose from, see {@link Form#SHAPES}. Empty: any. */
    public List<String> shapes = new ArrayList<>();
    /** How many blocks next to a mined one fall off with it, without loot of their own. */
    public int crumble;
    public int duration = 300;
    public String icon = "MAGMA_BLOCK";
    public int customModelData;
    public String itemModel = "";
    public final Weighted<Material> shell = new Weighted<>();
    public final Weighted<Material> core = new Weighted<>();
    /** Lines the crater. May be empty. */
    public final Weighted<Material> crater = new Weighted<>();
    /** Percent of shell blocks that are core blocks. */
    public double veins;
    public String trail = "flame";
    public int[] color = {255, 140, 40};
    public Loot shellLoot = new Loot();
    public Loot coreLoot = new Loot();
    public boolean sold;
    public double price;
    public String currency = "default";

    public MeteorType(String id) {
        this.id = id;
        this.name = id;
    }
}
