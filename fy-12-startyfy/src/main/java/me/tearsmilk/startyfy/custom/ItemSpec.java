package me.tearsmilk.startyfy.custom;

import me.tearsmilk.startyfy.hook.Hooks;
import me.tearsmilk.startyfy.util.Compat;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** One item of a menu file as it is written. Building the item needs the server, see {@link Look}; this part does not. */
final class ItemSpec {

    /** Click kinds an item can answer: the name in the file and the kind of click. */
    static final String[] CLICKS = {"left", "right", "shift-left", "shift-right", "middle", "drop"};

    final String key;
    final List<Integer> slots;
    /** 1 and up; 0 = on every page. */
    final int page;
    final String material;
    final String head;
    final Integer model;
    final String itemModel;
    final int amount;
    /** null = as the item is. */
    final Boolean glint;
    final boolean hideTooltip;
    /** Names of ItemFlag, or "ALL". */
    final List<String> hideFlags;
    final String name;
    final List<String> lore;
    final List<Condition> showIf;
    final List<Condition> clickIf;
    final ItemSpec otherwise;
    final String deny;
    /** "any" and the kinds of {@link #CLICKS}. */
    final Map<String, List<Action>> clicks;
    /** The question of the window that asks first; null = no window. */
    final String confirm;
    /** Armor trim (1.19.4+): pattern and material ids like "wild" and "emerald"; null = none. */
    final String trimPattern;
    final String trimMaterial;

    private ItemSpec(String key, ConfigurationSection s, int size, Consumer<String> bad, ItemSpec parent) {
        this.key = key;
        Consumer<String> here = m -> bad.accept("items." + key + ": " + m);
        this.slots = parent != null && !s.contains("slot") && !s.contains("slots") ? parent.slots
                : Collections.unmodifiableList(Slots.parse(s.contains("slots") ? s.get("slots") : s.get("slot"), size, here));
        if (parent == null && !s.contains("slot") && !s.contains("slots")) {
            here.accept("no slot (slot: 13, slots: [10, 11] or slots: \"0-8\")");
        }
        this.page = parent != null && !s.contains("page") ? parent.page : Math.max(0, s.getInt("page", 0));
        String mat = s.getString("material", s.getString("item"));
        this.head = s.getString("head", parent == null || mat != null ? null : parent.head);
        this.material = mat != null ? mat : parent != null ? parent.material : head != null ? "PLAYER_HEAD" : "STONE";
        if (mat != null && !known(mat)) {
            here.accept("unknown material " + mat);
        }
        Object cmd = s.contains("custom-model-data") ? s.get("custom-model-data") : s.get("cmd");
        Integer m = null;
        if (cmd != null) {
            try {
                m = Integer.parseInt(String.valueOf(cmd).trim());
            } catch (NumberFormatException e) {
                here.accept("custom-model-data needs a whole number: " + cmd);
            }
        }
        this.model = m;
        this.itemModel = s.getString("item-model", s.getString("model"));
        if (itemModel != null && !itemModel.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            here.accept("item-model is namespace:id in small letters, for example mypack:ruby: " + itemModel);
        }
        this.amount = Math.max(1, Math.min(99, s.getInt("amount", 1)));
        this.glint = s.contains("glint") ? Boolean.valueOf(s.getBoolean("glint")) : s.contains("glow") ? Boolean.valueOf(s.getBoolean("glow")) : null;
        this.hideTooltip = s.getBoolean("hide-tooltip", false);
        List<String> flags = new ArrayList<>();
        Object hf = s.get("hide-flags");
        if (hf instanceof Boolean) {
            if ((Boolean) hf) {
                flags.add("ALL");
            }
        } else if (hf != null) {
            for (String f : Condition.lines(hf)) {
                String up = f.trim().toUpperCase(Locale.ROOT);
                flags.add(up.equals("TRUE") || up.equals("ALL") ? "ALL" : up.startsWith("HIDE_") ? up : "HIDE_" + up);
            }
        }
        this.hideFlags = Collections.unmodifiableList(flags);
        this.name = s.getString("name", s.getString("display-name"));
        this.lore = s.isList("lore") ? Collections.unmodifiableList(s.getStringList("lore"))
                : s.isString("lore") ? Collections.singletonList(s.getString("lore")) : Collections.<String>emptyList();
        this.showIf = Condition.list(s.get("show-if"), here);
        this.clickIf = Condition.list(s.get("click-if"), here);
        this.deny = s.getString("deny-message", parent == null ? null : parent.deny);
        Map<String, List<Action>> c = new LinkedHashMap<>();
        Object any = s.contains("actions") ? s.get("actions") : s.get("click");
        if (any != null) {
            c.put("any", Action.list(any, here));
        }
        for (String kind : CLICKS) {
            if (s.contains(kind)) {
                c.put(kind, Action.list(s.get(kind), here));
            }
        }
        this.clicks = Collections.unmodifiableMap(c);
        Object ask = s.get("confirm");
        this.confirm = ask == null || Boolean.FALSE.equals(ask) || String.valueOf(ask).isEmpty() ? null : Boolean.TRUE.equals(ask) ? "" : String.valueOf(ask);
        String pattern = null;
        String material = null;
        if (s.isConfigurationSection("trim")) {
            pattern = s.getString("trim.pattern");
            material = s.getString("trim.material");
        } else if (s.isString("trim")) { // "wild emerald"
            String[] w = s.getString("trim").trim().split("\\s+");
            pattern = w[0];
            material = w.length > 1 ? w[1] : null;
        } else if (parent != null) {
            pattern = parent.trimPattern;
            material = parent.trimMaterial;
        }
        if (s.contains("trim") && (pattern == null || material == null || !pattern.matches("[A-Za-z_:]+") || !material.matches("[A-Za-z_:]+"))) {
            here.accept("trim: {pattern: wild, material: emerald} - " + s.get("trim"));
            pattern = null;
            material = null;
        }
        this.trimPattern = pattern == null ? null : pattern.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        this.trimMaterial = material == null ? null : material.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        ConfigurationSection other = s.getConfigurationSection("else-item");
        this.otherwise = other == null ? null : parent != null ? null : new ItemSpec(key + ".else-item", other, size, bad, this);
        if (other != null && parent != null) {
            here.accept("an else-item cannot have its own else-item");
        }
    }

    static ItemSpec parse(String key, ConfigurationSection s, int size, Consumer<String> bad) {
        return new ItemSpec(key, s, size, bad, null);
    }

    /** Whether the first word of an item line is an item this server knows (or one of Nexo, Oraxen, ItemsAdder, which may come later). */
    static boolean known(String line) {
        String first = line.trim().split("\\s+")[0];
        return Hooks.isCustomRef(first) || Compat.material(first) != null;
    }

    /** The actions for this kind of click ("left", "shift-right", ...): its own list, else the one for any click. */
    List<Action> actions(String kind) {
        List<Action> own = kind == null ? null : clicks.get(kind);
        if (own != null) {
            return own;
        }
        List<Action> any = clicks.get("any");
        return any == null ? Collections.<Action>emptyList() : any;
    }

    /** Something happens when it is clicked. */
    boolean clickable() {
        return !clicks.isEmpty() || !clickIf.isEmpty();
    }
}
