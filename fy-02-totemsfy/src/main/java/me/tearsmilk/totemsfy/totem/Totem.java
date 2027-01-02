package me.tearsmilk.totemsfy.totem;

import java.util.List;

/** One totem type, read from totems.yml. */
public final class Totem {

    /** A configured ability. */
    public static final class Ability {
        final String type;
        final Params params;
        final Abilities.Action action;

        Ability(String type, Params params, Abilities.Action action) {
            this.type = type;
            this.params = params;
            this.action = action;
        }
    }

    /** Resource-pack / core-shader trigger shown when the totem works. */
    public static final class Screen {
        public boolean enabled;
        public String glyph;
        public String color;
        public String font;
        public String channel;
        public int fadeIn;
        public int stay;
        public int fadeOut;
    }

    public String id;
    public int number;
    public String name;
    public List<String> description;
    public String color;
    public String item;
    public int customModelData;
    public String itemModel;
    public boolean glint;
    public int charges;
    public double cooldownSeconds;
    public double freeChargeChance;
    public boolean vanillaEffects;
    public boolean voidSave;
    public List<Ability> abilities;
    public String particle;
    public int particleCount;
    public String sound;
    public float pitch;
    public Screen screen;
    public boolean inShop;
    public double price;
    public String currency;
}
