package me.tearsmilk.skillsfy.engine;

/** What a skill gets XP for. Never changes. */
public final class Source {

    public enum Type {
        /** A block broken or a bush picked; "WHEAT ripe" = only a grown one. */
        BREAK,
        /** A creature killed; also MONSTERS, ANIMALS, PLAYER. */
        KILL,
        /** For each point of damage dealt to a creature. */
        DAMAGE,
        /** For each point of damage taken from a creature: its name, or the cause (ENTITY_ATTACK, PROJECTILE, MAGIC...). */
        HURT,
        /** For each point of damage taken by falling. */
        FALL,
        /** For each block of the way: WALK, SPRINT, SNEAK, SWIM, GLIDE, RIDE, BOAT; CLIMB for each block up a ladder, JUMP for each jump on the way. */
        DISTANCE,
        /** Something caught; also FISH, TREASURE, JUNK. */
        FISH,
        /** For each item made on a workbench. */
        CRAFT,
        /** For each item taken out of a furnace. */
        SMELT,
        /** For each bottle; the word is the ingredient. */
        BREW,
        /** For each level of the chosen offer (1 to 30) at an enchanting table; the word is the item. */
        ENCHANT,
        /** For each level paid at an anvil; the word is the item. */
        ANVIL,
        BREED, SHEAR, TAME,
        /** Something eaten or drunk. */
        EAT
    }

    /** How a creature was hit. */
    public enum With { ANY, MELEE, PROJECTILE }

    public final Type type;
    public final Keys xp;
    /** What has to be in the hand; null = anything. AIR = empty hand. */
    public final Keys tool;
    public final With with;

    Source(Type type, Keys xp, Keys tool, With with) {
        this.type = type;
        this.xp = xp;
        this.tool = tool;
        this.with = with;
    }
}
