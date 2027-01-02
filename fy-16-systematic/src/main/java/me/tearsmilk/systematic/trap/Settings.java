package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** config.yml as the plugin uses it, checked. A wrong value is reported and the default goes on. */
public final class Settings {

    /** Sound and particles of a moment. Sound null = none, particle null = none. */
    public record Effect(String sound, float volume, float pitch, Particle particle, int count) {}

    /** A place where traps may not stand. */
    public record Area(String name, String world, Box box) {}

    private Material itemMaterial = Material.IRON_INGOT;
    private boolean glow = true;
    private NamespacedKey model;
    private int width = 7;
    private int height = 7;
    private BlockData block;
    private Shape shape;
    private boolean anchorOffset;
    private int duration = 15;
    private int cooldown = 60;
    private boolean lockExisting = true;
    private boolean blockPearls = true;
    private boolean blockChorus = true;
    private final Set<String> disabledWorlds = new HashSet<>();
    private int spawnRadius = 64;
    private final List<Area> areas = new ArrayList<>();
    private boolean claims;
    private boolean recipe = true;
    private final List<String> rows = new ArrayList<>();
    private final Map<Character, Material> ingredients = new LinkedHashMap<>();
    private int recipeAmount = 1;
    private Effect create = new Effect(null, 1, 1, null, 0);
    private Effect remove = new Effect(null, 1, 1, null, 0);

    /** @param folder where a schematic of trap.shape lies */
    public static Settings load(ConfigurationSection c, java.io.File folder, List<String> problems) {
        Settings s = new Settings();
        String item = c.getString("item.material", "IRON_INGOT");
        Material m = Material.matchMaterial(item);
        if (m == null || !m.isItem() || m.isAir()) {
            problems.add("traps/config.yml, item.material: \"" + item + "\" is not an item, IRON_INGOT is used");
        } else {
            s.itemMaterial = m;
        }
        s.glow = c.getBoolean("item.glow", true);
        String model = c.getString("item.model", "");
        if (!model.isBlank()) {
            s.model = NamespacedKey.fromString(model.trim().toLowerCase(Locale.ROOT));
            if (s.model == null) {
                problems.add("traps/config.yml, item.model: \"" + model + "\" is not a name like \"myserver:trap\"");
            }
        }
        s.width = c.getInt("trap.width", 7);
        if (s.width < 3 || s.width > 31) {
            problems.add("traps/config.yml, trap.width: " + s.width + " is not from 3 to 31, 7 is used");
            s.width = 7;
        } else if (s.width % 2 == 0) {
            problems.add("traps/config.yml, trap.width: " + s.width + " is even, " + (s.width + 1) + " is used");
            s.width++;
        }
        s.height = c.getInt("trap.height", 7);
        if (s.height < 3 || s.height > 31) {
            problems.add("traps/config.yml, trap.height: " + s.height + " is not from 3 to 31, 7 is used");
            s.height = 7;
        }
        String block = c.getString("trap.block", "OBSIDIAN");
        s.block = blockData(block);
        if (s.block == null) {
            problems.add("traps/config.yml, trap.block: \"" + block + "\" is not a solid block that stays in place, OBSIDIAN is used");
            s.block = Material.OBSIDIAN.createBlockData();
        }
        String anchor = c.getString("trap.anchor", "center").trim().toLowerCase(Locale.ROOT);
        if (!anchor.equals("center") && !anchor.equals("offset")) {
            problems.add("traps/config.yml, trap.anchor: \"" + anchor + "\" is not center or offset, center is used");
            anchor = "center";
        }
        s.anchorOffset = anchor.equals("offset");
        s.shape = shape(c.getString("trap.shape", ""), folder, s, problems);
        s.duration = c.getInt("trap.duration", 15);
        if (s.duration < 1 || s.duration > 3600) {
            problems.add("traps/config.yml, trap.duration: " + s.duration + " is not from 1 to 3600, 15 is used");
            s.duration = 15;
        }
        s.cooldown = c.getInt("trap.cooldown", 60);
        if (s.cooldown < 0 || s.cooldown > 86400) {
            problems.add("traps/config.yml, trap.cooldown: " + s.cooldown + " is not from 0 to 86400, 60 is used");
            s.cooldown = 60;
        }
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
        s.claims = c.getBoolean("where.blocked-in-claims-of-others", false);
        s.recipe(c, problems);
        s.create = effect(c, "create", problems);
        s.remove = effect(c, "remove", problems);
        return s;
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

    private void recipe(ConfigurationSection c, List<String> problems) {
        recipe = c.getBoolean("recipe.enabled", true);
        List<String> rows = c.getStringList("recipe.shape");
        ConfigurationSection keys = c.getConfigurationSection("recipe.ingredients");
        boolean good = !rows.isEmpty() && rows.size() <= 3 && keys != null;
        int wide = rows.isEmpty() ? 0 : rows.get(0).length();
        for (String row : rows) {
            good &= row.length() == wide && wide >= 1 && wide <= 3;
        }
        if (good) {
            for (String k : keys.getKeys(false)) {
                Material m = Material.matchMaterial(keys.getString(k, ""));
                if (k.length() != 1 || m == null || !m.isItem() || m.isAir()) {
                    problems.add("traps/config.yml, recipe.ingredients." + k + ": \"" + keys.getString(k) + "\" is not one letter with an item");
                    good = false;
                } else {
                    ingredients.put(k.charAt(0), m);
                }
            }
            for (String row : rows) {
                for (char ch : row.toCharArray()) {
                    if (ch != ' ' && !ingredients.containsKey(ch)) {
                        problems.add("traps/config.yml, recipe.shape: the letter " + ch + " is not in recipe.ingredients");
                        good = false;
                    }
                }
            }
        } else if (recipe) {
            problems.add("traps/config.yml, recipe.shape: up to 3 rows of the same length, 1 to 3 letters each, and recipe.ingredients");
        }
        if (good) {
            this.rows.addAll(rows);
        } else {
            ingredients.clear();
            this.rows.addAll(List.of("I", "I", "I"));
            ingredients.put('I', Material.IRON_INGOT);
        }
        recipeAmount = Math.clamp(c.getInt("recipe.amount", 1), 1, 64);
    }

    private static Shape shape(String name, java.io.File folder, Settings s, List<String> problems) {
        Shape built = Shape.box(s.width, s.height, s.block.getAsString());
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) {
            return built;
        }
        String where = "traps/config.yml, trap.shape: \"" + name + "\"";
        if (name.contains("..") || name.contains("/") || name.contains("\\")) {
            problems.add(where + " must be only the name of a file in the traps folder; the built-in box is used");
            return built;
        }
        java.io.File file = new java.io.File(folder, name);
        if (!file.isFile()) {
            problems.add(where + ": there is no such file in the traps folder; the built-in box is used");
            return built;
        }
        Shape loaded;
        try {
            loaded = Shape.load(file, s.anchorOffset);
        } catch (java.io.IOException | RuntimeException e) {
            problems.add(where + " cannot be read: " + e.getMessage() + "; the built-in box is used");
            return built;
        }
        List<Shape.Cell> good = new ArrayList<>();
        Set<String> bad = new java.util.TreeSet<>();
        for (Shape.Cell cell : loaded.cells()) {
            try {
                good.add(new Shape.Cell(cell.dx(), cell.dy(), cell.dz(), Bukkit.createBlockData(cell.data()).getAsString()));
            } catch (IllegalArgumentException e) {
                bad.add(cell.data());
            }
        }
        if (!bad.isEmpty()) {
            problems.add(where + ": these blocks are unknown to this version of the game and are left out: " + String.join(", ", bad));
        }
        try {
            return Shape.of(good, name);
        } catch (java.io.IOException e) {
            problems.add(where + ": " + e.getMessage() + "; the built-in box is used");
            return built;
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

    public Material itemMaterial() {
        return itemMaterial;
    }

    public boolean glow() {
        return glow;
    }

    /** Null = the plain look. */
    public NamespacedKey model() {
        return model;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public BlockData block() {
        return block.clone();
    }

    /** What the trap builds. */
    public Shape shape() {
        return shape;
    }

    public int duration() {
        return duration;
    }

    public int cooldown() {
        return cooldown;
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

    public boolean recipe() {
        return recipe;
    }

    /** The rows of the recipe. */
    public List<String> rows() {
        return rows;
    }

    public Map<Character, Material> ingredients() {
        return ingredients;
    }

    public int recipeAmount() {
        return recipeAmount;
    }

    public Effect create() {
        return create;
    }

    public Effect remove() {
        return remove;
    }
}
