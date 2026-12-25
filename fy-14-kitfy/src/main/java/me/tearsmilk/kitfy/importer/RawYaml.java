package me.tearsmilk.kitfy.importer;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * YAML with items in it as plain maps. Bukkit makes every item while it reads the file: one bad item spoils all of it,
 * and a player head asks the internet. Here each item is made by itself, when somebody wants it.
 */
public final class RawYaml {

    /** What Bukkit calls the type of an object. */
    private static final String TYPE = "==";
    private static final String HIDDEN = "\u0001type";

    private RawYaml() {}

    /** Maps, lists, texts and numbers. */
    public static Map<String, Object> read(String text) throws InvalidConfigurationException {
        // the key stands alone at the begin of a line, also behind the dash of a list; the word inside of a text stays
        String safe = text.replaceAll("(?m)^(\\s*(?:- +)*)(?:==|'=='|\"==\"):(?=\\s)", "$1\"\\\\x01type\":");
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\u0002');
        y.loadFromString(safe);
        Map<String, Object> out = new LinkedHashMap<>();
        y.getValues(false).forEach((k, v) -> out.put(k, plain(v)));
        return out;
    }

    private static Object plain(Object value) {
        if (value instanceof ConfigurationSection) {
            return plain(((ConfigurationSection) value).getValues(false));
        }
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<?, ?>) value).forEach((k, v) -> out.put(HIDDEN.equals(k) ? TYPE : String.valueOf(k), plain(v)));
            return out;
        }
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            ((List<?>) value).forEach(v -> out.add(plain(v)));
            return out;
        }
        return value;
    }

    public static boolean isItem(Object value) {
        return value instanceof Map && String.valueOf(((Map<?, ?>) value).get(TYPE)).endsWith("ItemStack");
    }

    /** An item that was made, and what is different from the file. */
    public static final class Made {
        /** Null when this server cannot make it. */
        public ItemStack item;
        /** Why not, or what is missing; empty when all is well. */
        public String problem = "";
    }

    /** Not on a server thread: a head may ask the internet. */
    @SuppressWarnings("deprecation")
    public static Made make(Map<String, Object> raw) {
        Made out = new Made();
        Map<String, Object> map = new LinkedHashMap<>(raw);
        int here = Bukkit.getUnsafe().getDataVersion();
        boolean newer = map.get("v") instanceof Number && ((Number) map.get("v")).intValue() > here;
        if (newer) { // Bukkit refuses such an item as a whole; what this version knows of it is better than nothing
            map.put("v", here);
            map.computeIfPresent("meta", (k, v) -> oldNames(v));
        }
        String type = String.valueOf(map.getOrDefault("type", map.get("id"))); // the newest versions write id
        List<String> said = new ArrayList<>();
        Handler ear = new Handler() { // Bukkit tells the console and goes on
            @Override
            public void publish(LogRecord r) {
                said.add(r.getMessage() + (r.getThrown() == null ? "" : ", " + r.getThrown().getMessage()));
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        Logger bukkit = Logger.getLogger(ConfigurationSerialization.class.getName());
        boolean parents = bukkit.getUseParentHandlers();
        bukkit.setUseParentHandlers(false); // the report says it in one line, not in thirty
        bukkit.addHandler(ear);
        try {
            if (Material.matchMaterial(type) == null && Material.getMaterial(type) == null && !map.containsKey("id")) {
                out.problem = type + " does not exist in this version of the game";
                return out;
            }
            Map<String, Object> args = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                if (!k.equals(TYPE)) {
                    args.put(k, object(v));
                }
            });
            ItemStack item = ItemStack.deserialize(args);
            if (item == null || item.getType() == Material.AIR) {
                out.problem = type + " could not be made";
                return out;
            }
            out.item = item;
            out.problem = lost(raw, item);
            if (!said.isEmpty() && out.problem.isEmpty()) {
                out.problem = type + ": " + said.get(0);
            }
        } catch (RuntimeException | LinkageError e) {
            out.problem = type + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            bukkit.removeHandler(ear);
            bukkit.setUseParentHandlers(parents);
        }
        return out;
    }

    /** New files say minecraft:sharpness where old versions want DAMAGE_ALL. */
    @SuppressWarnings("deprecation")
    private static Object oldNames(Object meta) {
        if (!(meta instanceof Map)) {
            return meta;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        ((Map<?, ?>) meta).forEach((key, value) -> {
            Object now = value;
            if (String.valueOf(key).endsWith("enchants") && value instanceof Map) {
                Map<String, Object> names = new LinkedHashMap<>();
                ((Map<?, ?>) value).forEach((name, level) -> {
                    String id = String.valueOf(name);
                    Enchantment e = id.matches("minecraft:[a-z_]+") ? Enchantment.getByKey(NamespacedKey.minecraft(id.substring(10))) : null;
                    names.put(e == null ? id : e.getName(), level);
                });
                now = names;
            }
            out.put(String.valueOf(key), now);
        });
        return out;
    }

    /** Inner objects first, the way Bukkit does it. */
    private static Object object(Object value) {
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<?, ?>) value).forEach((k, v) -> out.put(String.valueOf(k), object(v)));
            if (out.containsKey(TYPE)) {
                Object made = ConfigurationSerialization.deserializeObject(out);
                if (made == null) {
                    throw new IllegalArgumentException(out.get(TYPE) + " cannot be read");
                }
                return made;
            }
            return out;
        }
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            ((List<?>) value).forEach(v -> out.add(object(v)));
            return out;
        }
        return value;
    }

    /** Settings of the file the finished item does not have: an older game drops what it does not know. */
    private static String lost(Map<String, Object> raw, ItemStack item) {
        if (!(raw.get("meta") instanceof Map)) {
            return "";
        }
        ItemMeta meta = item.getItemMeta(); // the item itself is written in another way by newer versions
        Map<String, Object> has = meta == null ? new LinkedHashMap<>() : meta.serialize();
        TreeSet<String> missing = new TreeSet<>();
        ((Map<?, ?>) raw.get("meta")).forEach((k, v) -> {
            String key = String.valueOf(k);
            boolean empty = v == null || v instanceof List && ((List<?>) v).isEmpty();
            if (!key.equals(TYPE) && !key.equals("meta-type") && !empty && !has.containsKey(key)) {
                missing.add(key);
            }
            if (key.equals("enchants") && v instanceof Map && has.get(key) instanceof Map && ((Map<?, ?>) has.get(key)).size() < ((Map<?, ?>) v).size()) {
                missing.add("some enchantments");
            }
        });
        return missing.isEmpty() ? "" : raw.get("type") + " is without " + String.join(", ", missing);
    }

}
