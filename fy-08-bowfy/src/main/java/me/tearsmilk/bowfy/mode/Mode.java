package me.tearsmilk.bowfy.mode;

import me.tearsmilk.bowfy.util.Colors;
import me.tearsmilk.bowfy.util.Params;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One ammunition mode (or a part: a projectile that only other projectiles launch).
 * Everything comes from modes.yml and never changes until a reload.
 */
public final class Mode {

    public enum Look { ARROW, ITEM, BLOCK, PARTICLES }

    public enum Hits { ENEMIES, ALLIES, ALL }

    public static final String[] TRIGGERS = {"on-shoot", "on-fly", "on-hit-entity", "on-hit-block", "on-kill", "on-expire"};

    public final String id;
    public final boolean part;
    public final String name;
    public final List<String> description;
    public final Rarity rarity;
    public final String icon;
    public final int[] rgb;
    public final double cooldown;
    public final Ammo ammo;
    public final boolean sold;
    public final double price;
    public final String currency;

    // --- how it is fired ---
    public final int count;
    public final double spread;
    public final boolean fan;
    public final int burst;
    public final int burstDelay;
    public final double minDamage;
    public final double minSpeed;

    // --- how it flies ---
    public final Look look;
    public final String item;
    public final double scale;
    public final double damage;
    public final double speed;
    public final double gravity;
    public final double drag;
    public final double size;
    public final int life;
    public final int pierce;
    public final int passBlocks;
    public final int bounce;
    public final double bounceLoss;
    public final double homingRadius;
    public final double homingTurn;
    public final int homingDelay;
    public final boolean homingAfterBounce;
    public final int stick;
    public final int returnAfter;
    public final Hits hits;
    public final List<String> flight;
    public final String trail;
    public final int trailCount;
    public final double trailSpread;
    public final Params raw;

    private final Map<String, List<ActionSpec>> actions = new HashMap<>();

    public Mode(String id, boolean part, Params p, Rarity rarity, String name, List<String> description, Params drawDefaults) {
        this.id = id;
        this.part = part;
        this.raw = p;
        this.rarity = rarity;
        this.name = name;
        this.description = description;
        this.icon = p.str("icon", "ARROW");
        this.rgb = Colors.rgb(p.str("color", "#FFFFFF"));
        this.cooldown = p.num("cooldown", 0D, 0D, 86400D);
        this.ammo = new Ammo(p.child("ammo"));
        Params shop = p.child("shop");
        this.sold = !part && shop.has("price") && shop.flag("sell", true);
        this.price = shop.num("price", 0D, 0D, 1e12);
        this.currency = shop.str("currency", null);

        Params shot = p.child("shot");
        this.count = shot.integer("count", 1, 1, 24);
        this.spread = shot.num("spread", 0D, 0D, 360D);
        this.fan = shot.str("pattern", "random").equalsIgnoreCase("fan");
        this.burst = shot.integer("burst", 1, 1, 40);
        this.burstDelay = shot.integer("burst-delay", 2, 1, 40);
        this.minDamage = shot.num("min-draw-damage", drawDefaults.num("min-damage", 0.25D), 0D, 1D);
        this.minSpeed = shot.num("min-draw-speed", drawDefaults.num("min-speed", 0.35D), 0.05D, 1D);

        Params f = p.child("projectile");
        Look l;
        try {
            l = Look.valueOf(f.str("look", "arrow").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            l = Look.ARROW;
        }
        this.look = l;
        this.item = f.str("item", "ARROW");
        this.scale = f.num("scale", 1D, 0.1D, 8D);
        this.damage = f.num("damage", 0D, 0D, 10_000D);
        // More than 6 blocks per tick would cross a whole chunk corner between two checks.
        this.speed = f.num("speed", 3D, 0.05D, 6D);
        this.gravity = f.num("gravity", 0.05D, -1D, 1D);
        this.drag = f.num("drag", 0.99D, 0.1D, 1.1D);
        this.size = f.num("size", 0.3D, 0D, 4D);
        this.life = Math.max(1, Math.min(1200, f.ticks("life", 5D)));
        this.pierce = f.integer("pierce", 0, 0, 1000);
        this.passBlocks = f.integer("pass-blocks", 0, 0, 64);
        this.bounce = f.integer("bounce", 0, 0, 64);
        this.bounceLoss = f.num("bounce-speed", 0.85D, 0.05D, 1.5D);
        Params h = f.child("homing");
        this.homingRadius = h.num("radius", 0D, 0D, 32D);
        this.homingTurn = Math.toRadians(h.num("turn", 12D, 0D, 180D));
        this.homingDelay = h.ticks("delay", 0D);
        this.homingAfterBounce = h.flag("after-bounce", false);
        this.stick = f.ticks("stick", 0D);
        this.returnAfter = f.ticks("return", 0D);
        Hits t;
        try {
            t = Hits.valueOf(f.str("hits", "enemies").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            t = Hits.ENEMIES;
        }
        this.hits = t;
        this.flight = f.strings("flight");
        Params tr = f.child("trail");
        this.trail = tr.str("particle", "");
        this.trailCount = tr.integer("count", 2, 0, 50);
        this.trailSpread = tr.num("spread", 0.03D, 0D, 4D);
        for (String trigger : TRIGGERS) {
            actions.put(trigger, ActionSpec.read(p.list(trigger)));
        }
    }

    public List<ActionSpec> actions(String trigger) {
        return actions.getOrDefault(trigger, Collections.emptyList());
    }
}
