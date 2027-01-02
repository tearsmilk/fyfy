package me.tearsmilk.bossfy.boss;

import me.tearsmilk.bossfy.ability.Ability;

/** One line of "abilities:" in a phase: what to cast and when. Immutable. */
public final class AbilitySlot {

    public enum Target { NEAREST, FARTHEST, RANDOM, TOP, WEAKEST }

    public final String type;
    public final Ability ability;
    /** Place in the file, for messages. */
    public final String where;
    public final int cooldown;
    public final int firstDelay;
    public final double weight;
    public final double minRange;
    public final double maxRange;
    public final int minPlayers;
    public final Target target;
    /** Cast once when the phase begins, not by the choice. */
    public final boolean onEnter;
    public final String say;

    AbilitySlot(String type, Ability ability, String where, int cooldown, int firstDelay, double weight, double minRange,
                double maxRange, int minPlayers, Target target, boolean onEnter, String say) {
        this.type = type;
        this.ability = ability;
        this.where = where;
        this.cooldown = cooldown;
        this.firstDelay = firstDelay;
        this.weight = weight;
        this.minRange = minRange;
        this.maxRange = maxRange;
        this.minPlayers = minPlayers;
        this.target = target;
        this.onEnter = onEnter;
        this.say = say;
    }
}
