package me.tearsmilk.systematic.combat;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One combat item of items/config.yml (items.ID). Kind "snowball": thrown like a snowball, slows everybody near where
 * it lands, a direct hit goes through armor. A wrong value is reported and the default goes on.
 */
public record CombatItem(String id, String kind, Material material, boolean glow, NamespacedKey model, int cooldown,
                         double radius, PotionEffectType effect, int amplifier, int effectSeconds, double damage,
                         boolean combatTag, int combatSeconds, boolean recipe, List<Material> ingredients, int amount) {

    public static final List<String> KINDS = List.of("snowball");

    static CombatItem load(String id, ConfigurationSection c, List<String> problems) {
        String at = "items/config.yml, items." + id + ".";
        String kind = c.getString("kind", "snowball").toLowerCase(Locale.ROOT);
        if (!KINDS.contains(kind)) {
            problems.add(at + "kind: \"" + kind + "\" is not one of " + KINDS + ", snowball is used");
            kind = "snowball";
        }
        Material m = Material.matchMaterial(c.getString("material", "SNOWBALL"));
        if (m != Material.SNOWBALL) {
            problems.add(at + "material: a thrown item must be SNOWBALL for now, SNOWBALL is used");
            m = Material.SNOWBALL;
        }
        NamespacedKey model = null;
        String text = c.getString("model", "");
        if (!text.isBlank()) {
            model = NamespacedKey.fromString(text.trim().toLowerCase(Locale.ROOT));
            if (model == null) {
                problems.add(at + "model: \"" + text + "\" is not a name like \"myserver:snow\"");
            }
        }
        int cooldown = range(c, "cooldown", 20, 0, 86400, at, problems);
        double radius = c.getDouble("radius", 5);
        if (radius < 0 || radius > 32) {
            problems.add(at + "radius: " + radius + " is not from 0 to 32, 5 is used");
            radius = 5;
        }
        String effectName = c.getString("effect.type", "slowness").toLowerCase(Locale.ROOT);
        PotionEffectType effect = org.bukkit.Registry.EFFECT.get(NamespacedKey.minecraft(effectName.replace("minecraft:", "")));
        if (effect == null) {
            problems.add(at + "effect.type: \"" + effectName + "\" is not an effect, slowness is used");
            effect = PotionEffectType.SLOWNESS;
        }
        int level = range(c, "effect.level", 2, 1, 10, at, problems);
        int seconds = range(c, "effect.seconds", 4, 0, 600, at, problems);
        double damage = c.getDouble("damage", 6);
        if (damage < 0 || damage > 100) {
            problems.add(at + "damage: " + damage + " is not from 0 to 100, 6 is used");
            damage = 6;
        }
        boolean recipe = c.getBoolean("recipe.enabled", true);
        List<Material> parts = new ArrayList<>();
        for (String name : c.getStringList("recipe.ingredients")) {
            Material p = Material.matchMaterial(name);
            if (p == null || !p.isItem() || p.isAir()) {
                problems.add(at + "recipe.ingredients: \"" + name + "\" is not an item; the recipe is off");
                recipe = false;
            } else {
                parts.add(p);
            }
        }
        if (recipe && (parts.isEmpty() || parts.size() > 9)) {
            problems.add(at + "recipe.ingredients: from 1 to 9 items; the recipe is off");
            recipe = false;
        }
        return new CombatItem(id, kind, m, c.getBoolean("glow", true), model, cooldown, radius, effect, level - 1, seconds, damage,
                c.getBoolean("combat-tag", true), Math.max(0, c.getInt("combat-seconds", 0)), recipe, List.copyOf(parts),
                Math.clamp(c.getInt("recipe.amount", 1), 1, 64));
    }

    private static int range(ConfigurationSection c, String key, int def, int lo, int hi, String at, List<String> problems) {
        int v = c.getInt(key, def);
        if (v < lo || v > hi) {
            problems.add(at + key + ": " + v + " is not from " + lo + " to " + hi + ", " + def + " is used");
            return def;
        }
        return v;
    }
}
