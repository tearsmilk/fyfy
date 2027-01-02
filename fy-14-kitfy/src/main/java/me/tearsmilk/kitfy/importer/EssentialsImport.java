package me.tearsmilk.kitfy.importer;

import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.FireworkEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** kits.yml of EssentialsX: "name amount enchantment:level name:... lore:...". Only reads. */
public final class EssentialsImport {

    private static final Map<String, String> ENCHANTS = new HashMap<>();
    private static final Map<String, String> SHORT = new HashMap<>();

    static {
        String[][] names = {{"sharpness", "alldamage", "alldmg", "sharp", "dal", "damageall"}, {"efficiency", "digspeed", "minespeed", "cutspeed", "ds", "eff"},
                {"unbreaking", "durability", "dura", "d"}, {"fortune", "lootbonusblocks", "blockslootbonus", "fort", "lbb"}, {"looting", "lootbonusmobs", "mobloot", "lbm"},
                {"protection", "protectionenvironmental", "prot", "protect", "p"}, {"feather_falling", "fallprotection", "featherfalling", "featherfall", "pfa"},
                {"fire_protection", "protectionfire", "fireprotection", "fireprot", "pf"}, {"blast_protection", "protectionexplosions", "blastprotection", "blastprotect", "pe"},
                {"projectile_protection", "protectionprojectile", "projectileprotection", "projprot", "pp"}, {"fire_aspect", "fireaspect", "fire", "fa"},
                {"knockback", "kback", "kb", "k"}, {"smite", "undeaddamage", "du"}, {"bane_of_arthropods", "arthropodsdamage", "baneofarthropods", "ardmg", "dar"},
                {"silk_touch", "silktouch", "softtouch", "st"}, {"power", "arrowdamage", "arrowpower", "ad"}, {"punch", "arrowknockback", "arrowkb", "ak"},
                {"flame", "flamearrow", "firearrow", "af"}, {"infinity", "infinitearrows", "infarrows", "infinite", "unlimited", "ai"}, {"respiration", "oxygen", "breathing", "o"},
                {"aqua_affinity", "waterworker", "aquaaffinity", "watermine", "ww"}, {"thorns", "highcrit", "thorn", "t"}, {"depth_strider", "depthstrider", "depth", "strider"},
                {"frost_walker", "frostwalker", "frost"}, {"mending"}, {"sweeping", "sweepingedge", "sweeping_edge"}, {"luck_of_the_sea", "luck", "luckofsea"}, {"lure", "rodlure"}};
        for (String[] n : names) {
            for (String one : n) {
                ENCHANTS.put(one, n[0]);
            }
        }
        String[][] made = {{"d", "DIAMOND_"}, {"i", "IRON_"}, {"g", "GOLDEN_"}, {"s", "STONE_"}, {"w", "WOODEN_"}, {"l", "LEATHER_"}, {"c", "CHAINMAIL_"}, {"n", "NETHERITE_"},
                {"diamond", "DIAMOND_"}, {"iron", "IRON_"}, {"gold", "GOLDEN_"}, {"stone", "STONE_"}, {"wood", "WOODEN_"}, {"leather", "LEATHER_"}, {"chain", "CHAINMAIL_"}};
        String[][] kinds = {{"sword", "SWORD"}, {"pickaxe", "PICKAXE"}, {"pick", "PICKAXE"}, {"axe", "AXE"}, {"shovel", "SHOVEL"}, {"spade", "SHOVEL"}, {"hoe", "HOE"},
                {"helmet", "HELMET"}, {"helm", "HELMET"}, {"chestplate", "CHESTPLATE"}, {"chest", "CHESTPLATE"}, {"leggings", "LEGGINGS"}, {"legs", "LEGGINGS"}, {"boots", "BOOTS"}};
        for (String[] m : made) {
            for (String[] k : kinds) {
                SHORT.put(m[0] + k[0], m[1] + k[1]);
            }
        }
        for (String[] s : new String[][] {{"writtenbook", "WRITTEN_BOOK"}, {"playerhead", "PLAYER_HEAD"}, {"skull", "PLAYER_HEAD"}, {"steak", "COOKED_BEEF"}, {"firework", "FIREWORK_ROCKET"},
                {"gapple", "GOLDEN_APPLE"}, {"exp", "EXPERIENCE_BOTTLE"}, {"expbottle", "EXPERIENCE_BOTTLE"}, {"enderpearl", "ENDER_PEARL"}, {"workbench", "CRAFTING_TABLE"}}) {
            SHORT.put(s[0], s[1]);
        }
    }

    private EssentialsImport() {}

    public static boolean fits(File plugin) {
        return new File(plugin, "kits.yml").isFile() && plugin.getName().toLowerCase(Locale.ROOT).startsWith("essentials");
    }

    public static Found read(File plugin) {
        Found out = new Found();
        List<File> files = new ArrayList<>();
        files.add(new File(plugin, "kits.yml"));
        File[] more = new File(plugin, "kits").listFiles((d, name) -> name.endsWith(".yml"));
        files.addAll(Arrays.asList(more == null ? new File[0] : more));
        for (File f : files) {
            try {
                Object kits = f.isFile() ? RawYaml.read(SafeFile.text(SafeFile.read(f))).get("kits") : null;
                if (kits instanceof Map) {
                    ((Map<?, ?>) kits).forEach((id, k) -> {
                        String name = String.valueOf(id).toLowerCase(Locale.ROOT);
                        if (!Kit.validId(name) || !(k instanceof Map)) {
                            out.notes.add(f.getName() + ": \"" + id + "\" cannot be the name of a kit here (small latin letters, digits, _ + and -)");
                        } else {
                            out.kits.add(kit(name, (Map<?, ?>) k));
                        }
                    });
                }
            } catch (IOException | InvalidConfigurationException e) {
                out.notes.add(f.getName() + " cannot be read: " + String.valueOf(e.getMessage()).split("\n")[0]);
            }
        }
        used(new File(plugin, "userdata"), out);
        return out;
    }

    private static Found.One kit(String id, Map<?, ?> y) {
        Found.One k = new Found.One(id);
        k.settings.put("name", "");
        Object delay = y.get("delay");
        double seconds = delay instanceof Number ? ((Number) delay).doubleValue() : 0;
        k.settings.put("cooldown", Span.text((long) Math.max(0, seconds)));
        k.settings.put("one-time", seconds < 0);
        k.settings.put("first-join", false);
        k.settings.put("permissions", Arrays.asList("essentials.kits." + id));
        List<Object> commands = new ArrayList<>();
        Object items = y.get("items");
        for (Object one : items instanceof List ? (List<?>) items : new ArrayList<>()) {
            String line = String.valueOf(one).trim();
            if (line.startsWith("/")) {
                commands.add(line.substring(1).replace("{USERNAME}", "{player}").replace("{PLAYER}", "{player}"));
            } else if (line.startsWith("$")) {
                k.notes.add("money is not a part of a kit here: " + line);
            } else {
                item(line, k);
            }
        }
        if (!commands.isEmpty()) {
            k.settings.put("commands", commands);
        }
        for (Object key : y.keySet()) {
            if (!Arrays.asList("delay", "items").contains(String.valueOf(key))) {
                k.notes.add("the setting " + key + " is not known here: " + y.get(key));
            }
        }
        return k;
    }

    /** Null when nobody knows it. */
    static Material material(String name) {
        String n = name.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        String plain = n.replaceAll("[_ -]", "");
        String known = SHORT.get(plain);
        Material m = Material.matchMaterial(known != null ? known : n);
        for (Material one : m == null ? Material.values() : new Material[0]) {
            if (one.name().replace("_", "").equalsIgnoreCase(plain) && !one.name().startsWith("LEGACY_")) {
                m = one;
            }
        }
        return m == null || !m.isItem() || m.isAir() ? null : m;
    }

    @SuppressWarnings("deprecation")
    private static void item(String line, Found.One k) {
        String[] f = line.split("\\s+");
        String[] type = f[0].split(":", 2);
        Material m = material(type[0]);
        if (m == null) {
            k.notes.add("item not known: " + line);
            return;
        }
        int amount = f.length > 1 && f[1].matches("\\d{1,4}") ? Math.max(1, Integer.parseInt(f[1])) : 1;
        ItemStack item = new ItemStack(m, amount);
        ItemMeta meta = item.getItemMeta();
        if (type.length > 1 && type[1].matches("\\d{1,5}") && meta instanceof Damageable) {
            ((Damageable) meta).setDamage(Integer.parseInt(type[1]));
        }
        FireworkEffect.Builder effect = null;
        for (int i = f.length > 1 && f[1].matches("\\d{1,4}") ? 2 : 1; i < f.length; i++) {
            String[] p = f[i].split("[:;+]", 2);
            String key = p[0].toLowerCase(Locale.ROOT);
            String value = p.length > 1 ? p[1] : "";
            String text = value.replace('_', ' ').replace('&', '\u00a7');
            if (key.equals("name")) {
                meta.setDisplayName(text);
            } else if (key.equals("lore")) {
                meta.setLore(Arrays.asList(text.split("\\|")));
            } else if (ENCHANTS.containsKey(key.replace("_", "")) || ENCHANTS.containsKey(key)) {
                String name = ENCHANTS.getOrDefault(key, ENCHANTS.get(key.replace("_", "")));
                Enchantment e = Enchantment.getByKey(NamespacedKey.minecraft(name));
                e = e == null && name.equals("sweeping") ? Enchantment.getByKey(NamespacedKey.minecraft("sweeping_edge")) : e;
                int level = value.matches("\\d{1,3}") ? Integer.parseInt(value) : 1;
                if (e == null) {
                    k.notes.add(m + ": the enchantment " + key + " does not exist in this version of the game");
                } else if (meta instanceof EnchantmentStorageMeta) {
                    ((EnchantmentStorageMeta) meta).addStoredEnchant(e, level, true);
                } else {
                    meta.addEnchant(e, level, true);
                }
            } else if (key.equals("player") || key.equals("owner")) {
                k.notes.add(m + ": the head of " + value + " has to be set in the editor of the kit");
            } else if (key.equals("color") && meta instanceof LeatherArmorMeta && value.matches("\\d{1,3},\\d{1,3},\\d{1,3}")) {
                String[] c = value.split(",");
                ((LeatherArmorMeta) meta).setColor(Color.fromRGB(Math.min(255, Integer.parseInt(c[0])), Math.min(255, Integer.parseInt(c[1])), Math.min(255, Integer.parseInt(c[2]))));
            } else if (meta instanceof FireworkMeta && Arrays.asList("color", "fade", "type", "shape", "effect", "power").contains(key)) {
                if (key.equals("color") && effect != null) {
                    add((FireworkMeta) meta, effect);
                    effect = null;
                }
                effect = effect == null ? FireworkEffect.builder() : effect;
                if (!firework((FireworkMeta) meta, effect, key, value)) {
                    k.notes.add(m + ": not understood: " + f[i]);
                }
            } else {
                k.notes.add(m + ": not understood: " + f[i]);
            }
        }
        if (effect != null) {
            add((FireworkMeta) meta, effect);
        }
        item.setItemMeta(meta);
        k.items.add(new Kits.Slot(-1, item, 1));
    }

    private static void add(FireworkMeta meta, FireworkEffect.Builder effect) {
        try {
            meta.addEffect(effect.build());
        } catch (IllegalStateException e) {
            // an effect without a colour is none
        }
    }

    private static boolean firework(FireworkMeta meta, FireworkEffect.Builder effect, String key, String value) {
        for (String one : value.toLowerCase(Locale.ROOT).split(",")) {
            try {
                switch (key) {
                    case "color":
                        effect.withColor(DyeColor.valueOf(one.toUpperCase(Locale.ROOT)).getFireworkColor());
                        break;
                    case "fade":
                        effect.withFade(DyeColor.valueOf(one.toUpperCase(Locale.ROOT)).getFireworkColor());
                        break;
                    case "type":
                    case "shape":
                        effect.with(one.equals("large") ? FireworkEffect.Type.BALL_LARGE : FireworkEffect.Type.valueOf(one.toUpperCase(Locale.ROOT)));
                        break;
                    case "effect":
                        effect.flicker(value.contains("twinkle")).trail(value.contains("trail"));
                        break;
                    default:
                        meta.setPower(Math.min(4, Integer.parseInt(one)));
                }
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return true;
    }

    /** userdata/UUID.yml, timestamps.kits: when a player claimed a kit last. */
    private static void used(File folder, Found out) {
        File[] files = folder.listFiles((d, name) -> name.length() == 40 && name.endsWith(".yml"));
        for (File f : files == null ? new File[0] : files) {
            try {
                Object stamps = RawYaml.read(SafeFile.text(SafeFile.read(f))).get("timestamps");
                Object kits = stamps instanceof Map ? ((Map<?, ?>) stamps).get("kits") : null;
                if (kits instanceof Map) {
                    java.util.UUID id = java.util.UUID.fromString(f.getName().substring(0, 36));
                    ((Map<?, ?>) kits).forEach((kit, time) -> {
                        if (time instanceof Number) {
                            out.used.add(new Found.Used(id, String.valueOf(kit).toLowerCase(Locale.ROOT), ((Number) time).longValue()));
                        }
                    });
                }
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                out.notes.add("userdata/" + f.getName() + " cannot be read");
            }
        }
    }
}
