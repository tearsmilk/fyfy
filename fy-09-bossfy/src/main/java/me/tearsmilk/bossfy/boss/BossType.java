package me.tearsmilk.bossfy.boss;

import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

import java.util.List;
import java.util.Map;

/** A boss from bosses.yml. Immutable; a running fight keeps the object it began with. */
public final class BossType {

    public enum Movement {
        /** The mob walks by itself, helped by the plugin where its own mind does not chase. */
        WALK,
        /** Flies towards the target at a set height above the floor. */
        HOVER,
        /** Stays where it is. */
        STATIC
    }

    public final String id;
    public final String theme;
    /** Raw text with colour tags. */
    public final String name;
    public final List<String> description;
    /** Material name or a custom item of Nexo/Oraxen/ItemsAdder. */
    public final String icon;
    public final EntityType entity;
    public final double size;
    public final boolean baby;
    public final boolean glowing;
    public final boolean silent;
    public final int[] color;
    public final BarStyle bar;

    public final double health;
    public final double healthPerFighter;
    public final double healthMax;
    public final double armor;
    public final double toughness;
    public final double speed;
    public final double knockbackResistance;
    public final Movement movement;
    public final double hoverHeight;

    public final double attackDamage;
    public final double attackReach;
    public final int attackCooldown;
    public final double attackKnockback;
    public final boolean vanillaAttacks;

    /** Slot (hand, off-hand, head, chest, legs, feet) to an item text. */
    public final Map<String, String> equipment;
    /** spawn, hurt, death, leave, attack to a sound key. */
    public final Map<String, String> sounds;
    /** spawn, death, leave: said in the arena. */
    public final Map<String, String> texts;
    public final List<Appearance.Factory> looks;

    public final double weight;
    /** Ticks, 0 = as in config.yml. */
    public final int timeLimit;
    /** The first one always begins at 1. */
    public final List<PhaseType> phases;
    /** Untouched blocks for the reward and core modules, or null. */
    public final ConfigurationSection loot;
    public final ConfigurationSection core;

    BossType(Builder b) {
        id = b.id;
        theme = b.theme;
        name = b.name;
        description = b.description;
        icon = b.icon;
        entity = b.entity;
        size = b.size;
        baby = b.baby;
        glowing = b.glowing;
        silent = b.silent;
        color = b.color;
        bar = b.bar;
        health = b.health;
        healthPerFighter = b.healthPerFighter;
        healthMax = b.healthMax;
        armor = b.armor;
        toughness = b.toughness;
        speed = b.speed;
        knockbackResistance = b.knockbackResistance;
        movement = b.movement;
        hoverHeight = b.hoverHeight;
        attackDamage = b.attackDamage;
        attackReach = b.attackReach;
        attackCooldown = b.attackCooldown;
        attackKnockback = b.attackKnockback;
        vanillaAttacks = b.vanillaAttacks;
        equipment = b.equipment;
        sounds = b.sounds;
        texts = b.texts;
        looks = b.looks;
        weight = b.weight;
        timeLimit = b.timeLimit;
        phases = b.phases;
        loot = b.loot;
        core = b.core;
    }

    /** Health for this many fighters (at least one). */
    public double healthFor(int fighters) {
        return Math.min(healthMax, health + healthPerFighter * Math.max(0, fighters - 1));
    }

    static final class Builder {
        String id;
        String theme;
        String name;
        List<String> description;
        String icon;
        EntityType entity;
        double size;
        boolean baby;
        boolean glowing;
        boolean silent;
        int[] color;
        BarStyle bar;
        double health;
        double healthPerFighter;
        double healthMax;
        double armor;
        double toughness;
        double speed;
        double knockbackResistance;
        Movement movement;
        double hoverHeight;
        double attackDamage;
        double attackReach;
        int attackCooldown;
        double attackKnockback;
        boolean vanillaAttacks;
        Map<String, String> equipment;
        Map<String, String> sounds;
        Map<String, String> texts;
        List<Appearance.Factory> looks;
        double weight;
        int timeLimit;
        List<PhaseType> phases;
        ConfigurationSection loot;
        ConfigurationSection core;
    }
}
