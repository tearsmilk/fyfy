package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.action.Step;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.ItemSpec;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.EntityType;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** One entry of drops.types. The file format is described in rains/coins.yml and the README. */
public final class DropType {

    public enum Kind { ITEM, MOB, PROJECTILE, BLOCK, PARTICLE }

    String id;
    Kind kind;
    double weight;
    /** Number or range given to {value}, rolled for every drop. */
    String value;
    int score;
    int lifetime;
    boolean glow;
    /** Shown above items and mobs, may use {value}. */
    String name;
    double speed;

    ItemSpec item;
    /** ITEM: the player really gets the item. Otherwise it only triggers on-drop-pickup and disappears. */
    boolean keep;

    EntityType entity;
    /** PROJECTILE, BLOCK and PARTICLE: hearts * 2 taken from the player hit. */
    String damage;

    Material block;
    Particle particle;
    int[] color;

    /** MOB: health, loot, xp, baby, burn, fall-damage, silent, interact, speed, target, equipment. */
    Conf options;

    List<Step> onSpawn;
    List<Step> onLand;
    List<Step> onPickup;
    List<Step> onHit;

    /** A mob made by an action and not listed in the file of the rain; takes the same options. */
    public static DropType mob(EntityType entity, Conf options) {
        DropType d = new DropType();
        d.id = entity.name().toLowerCase(Locale.ROOT);
        d.kind = Kind.MOB;
        d.entity = entity;
        d.options = options;
        d.value = options.str("value", "1");
        d.score = options.integer("score", 1);
        d.lifetime = options.ticks("lifetime", 0);
        d.glow = options.bool("glow", false);
        d.name = options.str("name", "");
        d.damage = "0";
        d.speed = 0.3;
        d.onSpawn = d.onLand = d.onPickup = d.onHit = Collections.emptyList();
        return d;
    }

    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    public Conf options() {
        return options;
    }
}
