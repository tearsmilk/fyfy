package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** One kind of trap of traps/config.yml (types.ID): its item, its shape, how long, its recipe. A wrong value is reported and the default goes on. */
public final class TrapType {

    private final String id;
    private Material material = Material.IRON_INGOT;
    private boolean glow = true;
    private NamespacedKey model;
    private int width = 7;
    private int height = 7;
    private BlockData block;
    private Shape shape;
    private boolean anchorOffset;
    private int duration = 15;
    private int cooldown = 60;
    private boolean escapable;
    private boolean carve = true;
    private boolean recipe = true;
    private final List<String> rows = new ArrayList<>();
    private final Map<Character, Material> ingredients = new LinkedHashMap<>();
    private int recipeAmount = 1;

    private TrapType(String id) {
        this.id = id;
    }

    /**
     * @param c      the section types.ID
     * @param folder where its schematic lies
     */
    static TrapType load(String id, ConfigurationSection c, File folder, List<String> problems) {
        TrapType t = new TrapType(id);
        String at = "traps/config.yml, types." + id + ".";
        String item = c.getString("material", "IRON_INGOT");
        Material m = Material.matchMaterial(item);
        if (m == null || !m.isItem() || m.isAir()) {
            problems.add(at + "material: \"" + item + "\" is not an item, IRON_INGOT is used");
        } else {
            t.material = m;
        }
        t.glow = c.getBoolean("glow", true);
        t.model = model(c.getString("model", ""), at + "model", problems);
        t.width = c.getInt("width", 7);
        if (t.width < 3 || t.width > 31) {
            problems.add(at + "width: " + t.width + " is not from 3 to 31, 7 is used");
            t.width = 7;
        } else if (t.width % 2 == 0) {
            problems.add(at + "width: " + t.width + " is even, " + (t.width + 1) + " is used");
            t.width++;
        }
        t.height = c.getInt("height", 7);
        if (t.height < 3 || t.height > 31) {
            problems.add(at + "height: " + t.height + " is not from 3 to 31, 7 is used");
            t.height = 7;
        }
        String block = c.getString("block", "OBSIDIAN");
        t.block = Settings.blockData(block);
        if (t.block == null) {
            problems.add(at + "block: \"" + block + "\" is not a solid block that stays in place, OBSIDIAN is used");
            t.block = Material.OBSIDIAN.createBlockData();
        }
        String anchor = c.getString("anchor", "center").trim().toLowerCase(Locale.ROOT);
        if (!anchor.equals("center") && !anchor.equals("offset")) {
            problems.add(at + "anchor: \"" + anchor + "\" is not center or offset, center is used");
            anchor = "center";
        }
        t.anchorOffset = anchor.equals("offset");
        t.shape = t.shape(c.getString("shape", ""), folder, at + "shape", problems);
        t.duration = c.getInt("duration", 15);
        if (t.duration < 1 || t.duration > 3600) {
            problems.add(at + "duration: " + t.duration + " is not from 1 to 3600, 15 is used");
            t.duration = 15;
        }
        t.cooldown = c.getInt("cooldown", 60);
        if (t.cooldown < 0 || t.cooldown > 86400) {
            problems.add(at + "cooldown: " + t.cooldown + " is not from 0 to 86400, 60 is used");
            t.cooldown = 60;
        }
        t.escapable = c.getBoolean("escapable", false);
        t.carve = c.getBoolean("carve", true);
        t.recipe(c, at, problems);
        return t;
    }

    static NamespacedKey model(String text, String where, List<String> problems) {
        if (text == null || text.isBlank()) {
            return null;
        }
        NamespacedKey k = NamespacedKey.fromString(text.trim().toLowerCase(Locale.ROOT));
        if (k == null) {
            problems.add(where + ": \"" + text + "\" is not a name like \"myserver:trap\"");
        }
        return k;
    }

    private void recipe(ConfigurationSection c, String at, List<String> problems) {
        recipe = c.getBoolean("recipe.enabled", true);
        List<String> given = c.getStringList("recipe.shape");
        ConfigurationSection keys = c.getConfigurationSection("recipe.ingredients");
        boolean good = !given.isEmpty() && given.size() <= 3 && keys != null;
        int wide = given.isEmpty() ? 0 : given.get(0).length();
        for (String row : given) {
            good &= row.length() == wide && wide >= 1 && wide <= 3;
        }
        if (good) {
            for (String k : keys.getKeys(false)) {
                Material m = Material.matchMaterial(keys.getString(k, ""));
                if (k.length() != 1 || m == null || !m.isItem() || m.isAir()) {
                    problems.add(at + "recipe.ingredients." + k + ": \"" + keys.getString(k) + "\" is not one letter with an item");
                    good = false;
                } else {
                    ingredients.put(k.charAt(0), m);
                }
            }
            for (String row : given) {
                for (char ch : row.toCharArray()) {
                    if (ch != ' ' && !ingredients.containsKey(ch)) {
                        problems.add(at + "recipe.shape: the letter " + ch + " is not in recipe.ingredients");
                        good = false;
                    }
                }
            }
        } else if (recipe) {
            problems.add(at + "recipe.shape: up to 3 rows of the same length, 1 to 3 letters each, and recipe.ingredients; the recipe is off");
        }
        if (good) {
            rows.addAll(given);
        } else {
            recipe = false;
            ingredients.clear();
        }
        recipeAmount = Math.clamp(c.getInt("recipe.amount", 1), 1, 64);
    }

    private Shape shape(String name, File folder, String where, List<String> problems) {
        Shape built = Shape.box(width, height, block.getAsString());
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) {
            return built;
        }
        where += ": \"" + name + "\"";
        if (name.contains("..") || name.contains("/") || name.contains("\\")) {
            problems.add(where + " must be only the name of a file in the traps folder; the built-in box is used");
            return built;
        }
        File file = new File(folder, name);
        if (!file.isFile()) {
            problems.add(where + ": there is no such file in the traps folder; the built-in box is used");
            return built;
        }
        Shape loaded;
        try {
            loaded = Shape.load(file, anchorOffset);
        } catch (IOException | RuntimeException e) {
            problems.add(where + " cannot be read: " + e.getMessage() + "; the built-in box is used");
            return built;
        }
        List<Shape.Cell> good = new ArrayList<>();
        Set<String> bad = new TreeSet<>();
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
            return Shape.of(good, name, loaded.frame());
        } catch (IOException e) {
            problems.add(where + ": " + e.getMessage() + "; the built-in box is used");
            return built;
        }
    }

    public String id() {
        return id;
    }

    public Material material() {
        return material;
    }

    public boolean glow() {
        return glow;
    }

    /** Null = the plain look. */
    public NamespacedKey model() {
        return model;
    }

    /** What the trap builds. */
    public Shape shape() {
        return shape;
    }

    public int duration() {
        return duration;
    }

    /** Seconds. */
    public int cooldown() {
        return cooldown;
    }

    /** Whether the escape item works inside. */
    public boolean escapable() {
        return escapable;
    }

    /** Whether it takes its whole box: what stands there goes for the time (air of the file too), and comes back. */
    public boolean carve() {
        return carve;
    }

    public boolean recipe() {
        return recipe;
    }

    public List<String> rows() {
        return rows;
    }

    public Map<Character, Material> ingredients() {
        return ingredients;
    }

    public int recipeAmount() {
        return recipeAmount;
    }
}
