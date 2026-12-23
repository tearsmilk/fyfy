package me.tearsmilk.skillsfy.perk;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Additions to the attributes of a player. They are taken away when he leaves, so nothing of them stays in the files of the server;
 * the health above the usual limit is remembered and given back.
 */
final class Attributes {

    private final Plugin plugin;
    private final NamespacedKey health;

    Attributes(Plugin plugin) {
        this.plugin = plugin;
        this.health = new NamespacedKey(plugin, "health");
    }

    /** The name without a prefix, as it is called now: MAX_HEALTH. null when this server does not have it. */
    static Attribute find(String name) {
        for (String n : new String[] {name, "GENERIC_" + name, "PLAYER_" + name}) {
            try {
                return (Attribute) Attribute.class.getField(n).get(null);
            } catch (ReflectiveOperationException ignored) {
                // another version, another name
            }
        }
        return null;
    }

    /** What should be added now; only what is different is touched. */
    void apply(Player p, State s, Map<String, Double> wanted) {
        for (String key : new ArrayList<>(s.attributes.keySet())) {
            if (!wanted.containsKey(key)) {
                set(p, key, 0);
                s.attributes.remove(key);
            }
        }
        wanted.forEach((key, v) -> {
            if (!v.equals(s.attributes.get(key))) {
                set(p, key, v);
                s.attributes.put(key, v);
            }
        });
    }

    /** @param key NAME or NAME% for a share of the usual value */
    private void set(Player p, String key, double value) {
        boolean percent = key.endsWith("%");
        Attribute a = find(percent ? key.substring(0, key.length() - 1) : key);
        AttributeInstance i = a == null ? null : p.getAttribute(a);
        if (i == null) {
            return;
        }
        String name = "skillsfy_" + key.toLowerCase(Locale.ROOT).replace("%", "_share");
        for (AttributeModifier m : new ArrayList<>(i.getModifiers())) {
            if (name(m).endsWith(name)) {
                i.removeModifier(m);
            }
        }
        if (value != 0) {
            i.addModifier(make(name, value, percent ? AttributeModifier.Operation.ADD_SCALAR : AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    private static String name(AttributeModifier m) {
        try {
            return String.valueOf(m.getClass().getMethod("getKey").invoke(m)); // since 1.21 modifiers have a key
        } catch (ReflectiveOperationException e) {
            return m.getName();
        }
    }

    private AttributeModifier make(String name, double value, AttributeModifier.Operation operation) {
        for (Constructor<?> c : AttributeModifier.class.getConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length > 2 && t[0] == NamespacedKey.class) {
                try {
                    NamespacedKey key = new NamespacedKey(plugin, name);
                    return (AttributeModifier) (t.length == 3 ? c.newInstance(key, value, operation)
                            : c.newInstance(key, value, operation, Class.forName("org.bukkit.inventory.EquipmentSlotGroup").getField("ANY").get(null)));
                } catch (ReflectiveOperationException ignored) {
                    // try the next one
                }
            }
        }
        return new AttributeModifier(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name, value, operation);
    }

    /** When he leaves. */
    void clear(Player p, State s) {
        if (s.attributes.containsKey("MAX_HEALTH") || s.attributes.containsKey("MAX_HEALTH%")) {
            p.getPersistentDataContainer().set(health, PersistentDataType.DOUBLE, p.getHealth());
        }
        apply(p, s, new HashMap<>());
    }

    /** After the first apply. Also when the server was killed: then the modifiers are still there and are replaced. */
    void welcome(Player p) {
        Double was = p.getPersistentDataContainer().get(health, PersistentDataType.DOUBLE);
        if (was != null) {
            p.getPersistentDataContainer().remove(health);
            double max = me.tearsmilk.skillsfy.util.Compat.attribute(p, "MAX_HEALTH");
            if (!p.isDead() && was > p.getHealth()) {
                p.setHealth(Math.min(was, max));
            }
        }
    }
}
