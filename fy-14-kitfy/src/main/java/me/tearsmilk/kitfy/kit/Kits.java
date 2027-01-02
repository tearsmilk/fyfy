package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.hook.Hooks;
import me.tearsmilk.kitfy.importer.RawYaml;
import me.tearsmilk.kitfy.util.SafeFile;
import me.tearsmilk.kitfy.util.Values;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** All kits: kits/NAME.yml says when and for whom, items/NAME.yml what. Read off the server threads. */
public final class Kits {

    /** An item for the file: where it goes, and an ItemStack, a raw map of one, or a text like DIAMOND or nexo:id. */
    public static final class Slot {
        public final int slot;
        public final Object item;
        public final int amount;

        /** @param amount only for a text, otherwise the item knows it */
        public Slot(int slot, Object item, int amount) {
            this.slot = slot;
            this.item = item;
            this.amount = amount;
        }
    }

    private final KitFyPlugin plugin;
    private final File folder;
    private final File items;
    private final Contents contents;
    private volatile Map<String, Kit> kits = Collections.emptyMap();
    private volatile boolean ready;

    public Kits(KitFyPlugin plugin, Contents contents) {
        this.plugin = plugin;
        this.contents = contents;
        this.folder = new File(plugin.getDataFolder(), "kits");
        this.items = new File(plugin.getDataFolder(), "items");
    }

    public File file(String id) {
        return new File(folder, id + ".yml");
    }

    public File itemsFile(String id) {
        return new File(items, id + ".yml");
    }

    /** False for a moment after the start. */
    public boolean ready() {
        return ready;
    }

    /** By order, then by name. */
    public Collection<Kit> all() {
        return kits.values();
    }

    public Kit get(String id) {
        return id == null ? null : kits.get(id.toLowerCase(Locale.ROOT));
    }

    /** Off the server threads. A file with a mistake keeps the kit as it was. */
    public synchronized void load() {
        Map<String, Kit> out = new TreeMap<>();
        Map<String, String> index = readIndex();
        Map<String, String> next = new TreeMap<>();
        File[] files = folder.listFiles((d, name) -> name.endsWith(".yml"));
        for (File f : files == null ? new File[0] : files) {
            String id = f.getName().substring(0, f.getName().length() - 4);
            if (!Kit.validId(id)) {
                plugin.getLogger().warning("kits/" + f.getName() + ": the name of a kit is made of small latin letters, digits, _ + and -; the file is left out");
                continue;
            }
            Kit old = kits.get(id);
            try {
                YamlConfiguration y = SafeFile.parse(SafeFile.read(f));
                Values v = new Values(y);
                Kit k = new Kit(id, y, v, version(id, index, next, old));
                v.problems().forEach(p -> plugin.getLogger().warning("kits/" + f.getName() + ", " + p));
                out.put(id, k);
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                plugin.getLogger().severe("kits/" + f.getName() + " has an error and was not loaded" + (old == null ? "" : ", the kit stays as it was") + ": " + e.getMessage());
                if (old != null) {
                    out.put(id, old);
                    next.put(id, index.getOrDefault(id, ""));
                }
            }
        }
        writeIndex(next);
        List<Kit> sorted = new ArrayList<>(out.values());
        sorted.sort(Comparator.comparingInt((Kit k) -> k.order).thenComparing(k -> k.id));
        Map<String, Kit> all = new LinkedHashMap<>();
        sorted.forEach(k -> all.put(k.id, k));
        kits = Collections.unmodifiableMap(all);
        ready = true;
    }

    /** The items; known ones come from the archive exactly as they were given before. */
    private Version version(String id, Map<String, String> index, Map<String, String> next, Kit old) {
        File f = itemsFile(id);
        try {
            byte[] bytes = SafeFile.read(f);
            String text = bytes == null ? "" : SafeFile.text(bytes);
            String source = Version.hash(text + "\n" + Bukkit.getBukkitVersion());
            String[] known = index.getOrDefault(id, "").split(" ");
            if (known.length == 2 && known[0].equals(source)) {
                Version v = contents.get(known[1]);
                if (v != null) {
                    next.put(id, source + " " + v.hash);
                    return v;
                }
            }
            List<String> problems = new ArrayList<>();
            Version v = make(RawYaml.read(text), problems);
            contents.keep(v);
            List<ItemStack> items = new ArrayList<>();
            List<Integer> slots = new ArrayList<>();
            v.entries.forEach(e -> {
                ItemStack item = e.item();
                if (item != null) {
                    items.add(item);
                    slots.add(e.slot);
                }
            });
            if (Placer.all(new ItemStack[41], items, slots, true) > 0) {
                problems.add("this is more than an empty inventory holds, nobody can open it");
            }
            problems.forEach(p -> plugin.getLogger().warning("items/" + id + ".yml: " + p));
            next.put(id, source + " " + v.hash);
            return v;
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            plugin.getLogger().severe("items/" + id + ".yml has an error" + (old == null || old.version == null ? ", the kit cannot be given" : ", the items stay as they were") + ": " + e.getMessage());
            return old == null ? null : old.version;
        }
    }

    /** @param problems gets a line for every item that cannot be made, or not whole */
    @SuppressWarnings("unchecked")
    public static Version make(Map<String, Object> yaml, List<String> problems) {
        List<Version.Entry> out = new ArrayList<>();
        Object list = yaml.get("items");
        if (list != null && !(list instanceof List)) {
            throw new IllegalArgumentException("\"items\" is not a list");
        }
        int n = 0;
        for (Object one : list == null ? Collections.emptyList() : (List<Object>) list) {
            n++;
            Map<String, Object> m = one instanceof Map ? (Map<String, Object>) one : Collections.singletonMap("item", one);
            if (RawYaml.isItem(m)) {
                m = Collections.singletonMap("item", m);
            }
            int slot = m.get("slot") instanceof Number ? ((Number) m.get("slot")).intValue() : -1;
            Object item = m.get("item");
            String code;
            if (RawYaml.isItem(item)) {
                RawYaml.Made made = RawYaml.make((Map<String, Object>) item);
                code = Version.code(made.item);
                if (!made.problem.isEmpty()) {
                    problems.add("item " + n + ", " + made.problem);
                }
            } else if (item instanceof ItemStack) {
                code = Version.code((ItemStack) item);
            } else {
                int amount = m.get("amount") instanceof Number ? Math.max(1, ((Number) m.get("amount")).intValue()) : 1;
                code = simple(String.valueOf(item), amount);
                if (code.equals("?")) {
                    problems.add("item " + n + ", " + item + " does not exist in this version of the game");
                }
            }
            out.add(new Version.Entry(slot, code));
        }
        return Version.of(out);
    }

    /** STONE_SWORD, STONE_SWORD|WOODEN_SWORD, or an item of another plugin. */
    private static String simple(String ref, int amount) {
        if (Hooks.isCustomRef(ref)) {
            return "ref:" + ref + "*" + amount;
        }
        for (String one : ref.split("\\|")) {
            Material m = Material.matchMaterial(one.trim());
            if (m != null && m.isItem() && !m.isAir()) {
                return Version.code(new ItemStack(m, amount));
            }
        }
        return "?";
    }

    // ---------------------------------------------------------------- writing

    /** items/NAME.yml as text. An item nobody can make here stays in the file as it is. */
    public static String text(List<Slot> slots) {
        List<Object> list = new ArrayList<>();
        for (Slot s : slots) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (s.slot >= 0) {
                m.put("slot", s.slot);
            }
            m.put("item", s.item);
            if (s.item instanceof String && s.amount != 1) {
                m.put("amount", s.amount);
            }
            list.add(m);
        }
        YamlConfiguration y = new YamlConfiguration();
        y.options().header("slot: 0-35 as in the inventory, 36 boots, 37 leggings, 38 chestplate, 39 helmet, 40 off hand. Without it the item goes anywhere.\n"
                + "item: a whole item, or just DIAMOND_SWORD, nexo:id, oraxen:id, itemsadder:namespace:id; then with amount.");
        y.set("items", list);
        return y.saveToString();
    }

    /** What the file holds now, for the editor; what cannot be made here is in there as a raw map. */
    @SuppressWarnings("unchecked")
    public List<Slot> slots(String id) throws IOException, InvalidConfigurationException {
        byte[] bytes = SafeFile.read(itemsFile(id));
        List<Slot> out = new ArrayList<>();
        Object list = bytes == null ? null : RawYaml.read(SafeFile.text(bytes)).get("items");
        for (Object one : list instanceof List ? (List<Object>) list : Collections.emptyList()) {
            Map<String, Object> m = one instanceof Map && !RawYaml.isItem(one) ? (Map<String, Object>) one : Collections.singletonMap("item", one);
            out.add(new Slot(m.get("slot") instanceof Number ? ((Number) m.get("slot")).intValue() : -1, m.get("item"),
                    m.get("amount") instanceof Number ? ((Number) m.get("amount")).intValue() : 1));
        }
        return out;
    }

    /** Where the items of a kit came from last time, so that nothing is made anew without need: "NAME=HASH OF THE FILE HASH OF THE CONTENTS". */
    private Map<String, String> readIndex() {
        Map<String, String> out = new TreeMap<>();
        try {
            byte[] text = SafeFile.read(new File(plugin.getDataFolder(), "contents/index.txt"));
            for (String line : text == null ? new String[0] : SafeFile.text(text).split("\n")) {
                int split = line.indexOf('=');
                if (split > 0) {
                    out.put(line.substring(0, split), line.substring(split + 1));
                }
            }
        } catch (IOException | InvalidConfigurationException e) {
            // then every kit is read from its own file
        }
        return out;
    }

    private void writeIndex(Map<String, String> index) {
        List<String> lines = new ArrayList<>();
        index.forEach((k, v) -> lines.add(k + "=" + v));
        try {
            SafeFile.write(new File(plugin.getDataFolder(), "contents/index.txt"), String.join("\n", lines) + "\n");
        } catch (IOException e) {
            plugin.getLogger().warning("contents/index.txt could not be written: " + e.getMessage());
        }
    }
}
