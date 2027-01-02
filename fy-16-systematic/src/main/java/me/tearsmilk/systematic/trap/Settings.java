package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** traps/config.yml as the plugin uses it, checked. A wrong value is reported and the default goes on. */
public final class Settings {

    /** Sound and particles of a moment. Sound null = none, particle null = none. */
    public record Effect(String sound, float volume, float pitch, Particle particle, int count) {}

    /** A place where traps may not stand. */
    public record Area(String name, String world, Box box) {}

    /** The escape item (Ливалка). */
    public record Escape(Material material, boolean glow, NamespacedKey model, int chance, int cooldown,
                         boolean recipe, List<Material> ingredients, int amount) {}

    private final Map<String, TrapType> types = new LinkedHashMap<>();
    private boolean sharedCooldown = true;
    private boolean lockExisting = true;
    private boolean blockPearls = true;
    private boolean blockChorus = true;
    private final Set<String> disabledWorlds = new HashSet<>();
    private int spawnRadius = 64;
    private final List<Area> areas = new ArrayList<>();
    private boolean claims = true;
    private final Set<Material> neverReplace = java.util.EnumSet.noneOf(Material.class);
    private Escape escape;
    private Effect create = new Effect(null, 1, 1, null, 0);
    private Effect remove = new Effect(null, 1, 1, null, 0);
    private Effect escaped = new Effect(null, 1, 1, null, 0);

    /** @param folder the traps folder, where the schematics lie */
    public static Settings load(ConfigurationSection c, File folder, List<String> problems) {
        Settings s = new Settings();
        ConfigurationSection all = c.getConfigurationSection("types");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                if (!id.matches("[a-z0-9_-]{1,32}")) {
                    problems.add("traps/config.yml, types." + id + ": the id must be small latin letters, digits, _ or -; left out");
                } else if (id.equals("livalka")) {
                    problems.add("traps/config.yml, types.livalka: this id is taken by the escape item; left out");
                } else if (all.isConfigurationSection(id)) {
                    s.types.put(id, TrapType.load(id, all.getConfigurationSection(id), folder, problems));
                }
            }
        }
        if (s.types.isEmpty()) {
            problems.add("traps/config.yml, types: there is no trap; a plain box of obsidian is used");
            s.types.put("trap1", TrapType.load("trap1", new org.bukkit.configuration.MemoryConfiguration(), folder, new ArrayList<>()));
        }
        s.sharedCooldown = c.getBoolean("trap.shared-cooldown", true);
        s.lockExisting = c.getBoolean("trap.lock-existing", true);
        s.blockPearls = c.getBoolean("trap.block-pearls", true);
        s.blockChorus = c.getBoolean("trap.block-chorus", true);
        for (String w : c.getStringList("where.disabled-worlds")) {
            s.disabledWorlds.add(w.toLowerCase(Locale.ROOT));
        }
        s.spawnRadius = c.getInt("where.spawn-radius", 64);
        if (s.spawnRadius < 0) {
            problems.add("traps/config.yml, where.spawn-radius: " + s.spawnRadius + " is below 0, 0 (no spawn area) is used");
            s.spawnRadius = 0;
        }
        ConfigurationSection areas = c.getConfigurationSection("where.areas");
        if (areas != null) {
            for (String name : areas.getKeys(false)) {
                Area a = area(name, areas.getString(name, ""));
                if (a == null) {
                    problems.add("traps/config.yml, where.areas." + name + ": \"" + areas.getString(name) + "\" is not \"world x1 y1 z1 x2 y2 z2\"");
                } else {
                    s.areas.add(a);
                }
            }
        }
        s.claims = c.getBoolean("where.blocked-in-claims-of-others", true);
        List<String> never = c.isList("trap.never-replace") ? c.getStringList("trap.never-replace")
                : List.of("BEDROCK", "BARRIER", "END_PORTAL_FRAME", "END_PORTAL", "NETHER_PORTAL", "END_GATEWAY", "COMMAND_BLOCK",
                "CHAIN_COMMAND_BLOCK", "REPEATING_COMMAND_BLOCK", "STRUCTURE_BLOCK", "JIGSAW", "LIGHT");
        for (String name : never) {
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isBlock()) {
                problems.add("traps/config.yml, trap.never-replace: \"" + name + "\" is not a block");
            } else {
                s.neverReplace.add(m);
            }
        }
        s.escape = escape(c, problems);
        s.create = effect(c, "create", problems);
        s.remove = effect(c, "remove", problems);
        s.escaped = effect(c, "escape", problems);
        return s;
    }

    private static Escape escape(ConfigurationSection c, List<String> problems) {
        String at = "traps/config.yml, livalka.";
        Material m = Material.matchMaterial(c.getString("livalka.material", "FIREWORK_ROCKET"));
        if (m == null || !m.isItem() || m.isAir()) {
            problems.add(at + "material: \"" + c.getString("livalka.material") + "\" is not an item, FIREWORK_ROCKET is used");
            m = Material.FIREWORK_ROCKET;
        }
        int chance = c.getInt("livalka.chance", 50);
        if (chance < 0 || chance > 100) {
            problems.add(at + "chance: " + chance + " is not from 0 to 100, 50 is used");
            chance = 50;
        }
        int cooldown = c.getInt("livalka.cooldown", 10);
        if (cooldown < 0 || cooldown > 86400) {
            problems.add(at + "cooldown: " + cooldown + " is not from 0 to 86400, 10 is used");
            cooldown = 10;
        }
        boolean recipe = c.getBoolean("livalka.recipe.enabled", true);
        List<Material> parts = new ArrayList<>();
        for (String name : c.getStringList("livalka.recipe.ingredients")) {
            Material p = Material.matchMaterial(name);
            if (p == null || !p.isItem() || p.isAir()) {
                problems.add(at + "recipe.ingredients: \"" + name + "\" is not an item");
                recipe = false;
            } else {
                parts.add(p);
            }
        }
        if (recipe && (parts.isEmpty() || parts.size() > 9)) {
            problems.add(at + "recipe.ingredients: from 1 to 9 items; the recipe is off");
            recipe = false;
        }
        return new Escape(m, c.getBoolean("livalka.glow", false), TrapType.model(c.getString("livalka.model", ""), at + "model", problems),
                chance, cooldown, recipe, List.copyOf(parts), Math.clamp(c.getInt("livalka.recipe.amount", 1), 1, 64));
    }

    /** @param text "world x1 y1 z1 x2 y2 z2", the corners in any order; null when it is not */
    static Area area(String name, String text) {
        String[] p = text.trim().split("\\s+");
        if (p.length != 7) {
            return null;
        }
        try {
            int[] n = new int[6];
            for (int i = 0; i < 6; i++) {
                n[i] = Integer.parseInt(p[i + 1]);
            }
            return new Area(name, p[0], new Box(Math.min(n[0], n[3]), Math.min(n[1], n[4]), Math.min(n[2], n[5]),
                    Math.max(n[0], n[3]), Math.max(n[1], n[4]), Math.max(n[2], n[5])));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Null when it is no solid block that stays where it is put. */
    static BlockData blockData(String text) {
        BlockData data;
        try {
            Material m = Material.matchMaterial(text.trim());
            data = m != null ? (m.isBlock() ? m.createBlockData() : null) : Bukkit.createBlockData(text.trim().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
        return data == null || !data.getMaterial().isSolid() || data.getMaterial().hasGravity() ? null : data;
    }

    private static Effect effect(ConfigurationSection c, String moment, List<String> problems) {
        String path = "effects." + moment + ".";
        String sound = c.getString(path + "sound", "").trim().toLowerCase(Locale.ROOT);
        if (!sound.isEmpty() && NamespacedKey.fromString(sound) == null) {
            problems.add("traps/config.yml, " + path + "sound: \"" + sound + "\" is not the name of a sound");
            sound = "";
        }
        Particle particle = null;
        String p = c.getString(path + "particle", "").trim();
        if (!p.isEmpty()) {
            try {
                particle = Particle.valueOf(p.toUpperCase(Locale.ROOT));
                if (particle.getDataType() != Void.class) {
                    problems.add("traps/config.yml, " + path + "particle: " + p + " needs extra data, take another one");
                    particle = null;
                }
            } catch (IllegalArgumentException e) {
                problems.add("traps/config.yml, " + path + "particle: \"" + p + "\" is not a particle");
            }
        }
        return new Effect(sound.isEmpty() ? null : sound, (float) c.getDouble(path + "volume", 1), (float) c.getDouble(path + "pitch", 1),
                particle, Math.max(0, c.getInt(path + "count", 0)));
    }

    /** The kinds of trap in the order of the file. */
    public Collection<TrapType> types() {
        return Collections.unmodifiableCollection(types.values());
    }

    /** Null when there is no such one. */
    public TrapType type(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    /** The first one: what an item without a kind is, and what /trap give gives when no kind is named. */
    public TrapType first() {
        return types.values().iterator().next();
    }

    /** One cooldown for all kinds, or one for each. */
    public boolean sharedCooldown() {
        return sharedCooldown;
    }

    public boolean lockExisting() {
        return lockExisting;
    }

    public boolean blockPearls() {
        return blockPearls;
    }

    public boolean blockChorus() {
        return blockChorus;
    }

    public boolean disabledIn(String world) {
        return disabledWorlds.contains(world.toLowerCase(Locale.ROOT));
    }

    public int spawnRadius() {
        return spawnRadius;
    }

    public List<Area> areas() {
        return areas;
    }

    public boolean claims() {
        return claims;
    }

    /** Blocks a carving trap leaves where they are. */
    public boolean neverReplace(Material m) {
        return neverReplace.contains(m);
    }

    public Escape escape() {
        return escape;
    }

    public Effect create() {
        return create;
    }

    public Effect remove() {
        return remove;
    }

    public Effect escaped() {
        return escaped;
    }
}
