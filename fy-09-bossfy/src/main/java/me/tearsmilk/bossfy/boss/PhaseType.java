package me.tearsmilk.bossfy.boss;

import org.bukkit.boss.BarColor;

import java.util.List;

/** One phase of a boss. Immutable. */
public final class PhaseType {

    /** Begins when the health falls to this part (1 = from the start). */
    public final double at;
    public final String name;
    /** Said in the arena when the phase begins, "" = nothing. */
    public final String say;
    public final String sound;
    public final BarColor color;
    /** Multipliers of the values of the boss. */
    public final double speed;
    public final double damage;
    /** Ticks at the beginning when the boss takes no damage and does not act. */
    public final int immune;
    /** Ticks between two abilities. */
    public final int pause;
    public final List<AbilitySlot> abilities;

    PhaseType(double at, String name, String say, String sound, BarColor color, double speed, double damage, int immune, int pause,
              List<AbilitySlot> abilities) {
        this.at = at;
        this.name = name;
        this.say = say;
        this.sound = sound;
        this.color = color;
        this.speed = speed;
        this.damage = damage;
        this.immune = immune;
        this.pause = pause;
        this.abilities = abilities;
    }
}
