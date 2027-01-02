package me.tearsmilk.systematic.combat;

import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** The combat items (items/config.yml, items/messages.yml): what they are, their look and their recipes. Main thread. */
public final class CombatItems {

    /** The mark: the id of the item. */
    public static final NamespacedKey MARK = new NamespacedKey("systematic", "combat_item");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final Map<String, CombatItem> items = new LinkedHashMap<>();
    private final Set<String> disabledWorlds = new HashSet<>();
    private int spawnRadius = 64;
    private volatile Messages messages = new Messages(new YamlConfiguration());
    private final List<NamespacedKey> recipes = new ArrayList<>();

    public void load(YamlConfiguration config, YamlConfiguration texts, List<String> problems) {
        items.clear();
        ConfigurationSection all = config.getConfigurationSection("items");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                if (!id.matches("[a-z0-9_-]{1,32}")) {
                    problems.add("items/config.yml, items." + id + ": the id must be small latin letters, digits, _ or -; left out");
                } else if (all.isConfigurationSection(id)) {
                    items.put(id, CombatItem.load(id, all.getConfigurationSection(id), problems));
                }
            }
        }
        disabledWorlds.clear();
        for (String w : config.getStringList("where.disabled-worlds")) {
            disabledWorlds.add(w.toLowerCase(Locale.ROOT));
        }
        spawnRadius = Math.max(0, config.getInt("where.spawn-radius", 64));
        messages = new Messages(texts);
    }

    public Messages messages() {
        return messages;
    }

    public Collection<CombatItem> all() {
        return items.values();
    }

    /** Null when there is no such one. */
    public CombatItem get(String id) {
        return id == null ? null : items.get(id.toLowerCase(Locale.ROOT));
    }

    /** The combat item this stack is, or null. */
    public CombatItem of(ItemStack stack) {
        String id = id(stack);
        return id == null ? null : items.get(id);
    }

    /** The id in the mark, also of an item no longer in the file; null for no combat item. */
    public static String id(ItemStack stack) {
        return stack == null || stack.getType().isAir() ? null : stack.getPersistentDataContainer().get(MARK, PersistentDataType.STRING);
    }

    public static boolean is(ItemStack stack) {
        return id(stack) != null;
    }

    /** Where a combat item may work: not in a switched off world and not near the spawn. */
    public boolean allowedAt(Location at) {
        World w = at.getWorld();
        if (w == null || disabledWorlds.contains(w.getName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (spawnRadius > 0) {
            Location s = w.getSpawnLocation();
            double dx = at.getX() - s.getX();
            double dz = at.getZ() - s.getZ();
            if (dx * dx + dz * dz < (double) spawnRadius * spawnRadius) {
                return false;
            }
        }
        return true;
    }

    public static NamespacedKey group(CombatItem item) {
        return new NamespacedKey("systematic", "combat_" + item.id());
    }

    public ItemStack create(CombatItem item, int amount) {
        ItemStack stack = new ItemStack(item.material(), Math.max(1, Math.min(64, amount)));
        stack.editPersistentDataContainer(d -> d.set(MARK, PersistentDataType.STRING, item.id()));
        return render(stack);
    }

    /** Name, lines and look as the files say now; the same stack when it is none of ours. */
    public ItemStack render(ItemStack stack) {
        CombatItem item = of(stack);
        if (item == null) {
            return stack;
        }
        String[] values = values(item);
        String base = "items." + item.id() + ".";
        String name = messages.raw(base + "name", item.id());
        List<String> lore = messages.rawList(base + "lore");
        stack.editMeta(meta -> {
            meta.customName(line(Messages.format(null, name, values)));
            List<Component> lines = new ArrayList<>();
            for (String l : lore) {
                lines.add(line(Messages.format(null, l, values)));
            }
            meta.lore(lines);
            meta.setEnchantmentGlintOverride(item.glow() ? Boolean.TRUE : null);
            meta.setItemModel(item.model());
            UseCooldownComponent c = meta.getUseCooldown();
            c.setCooldownSeconds(Math.max(1, item.cooldown()));
            c.setCooldownGroup(group(item));
            meta.setUseCooldown(c);
        });
        return stack;
    }

    /** The numbers of an item for the texts. */
    public static String[] values(CombatItem item) {
        return new String[] {"radius", num(item.radius()), "cooldown", String.valueOf(item.cooldown()), "level", String.valueOf(item.amplifier() + 1),
                "seconds", String.valueOf(item.effectSeconds()), "damage", num(item.damage()), "hearts", num(item.damage() / 2)};
    }

    private static String num(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static Component line(String parsed) {
        return LEGACY.deserialize(parsed).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** The recipes as the files say now; the ones from before go first. */
    public void installRecipes(Logger log) {
        boolean changed = false;
        for (NamespacedKey k : recipes) {
            changed |= Bukkit.removeRecipe(k, false);
        }
        recipes.clear();
        for (CombatItem item : items.values()) {
            if (!item.recipe()) {
                continue;
            }
            NamespacedKey key = new NamespacedKey("systematic", "combat_" + item.id());
            ShapelessRecipe r = new ShapelessRecipe(key, create(item, item.amount()));
            for (Material m : item.ingredients()) {
                r.addIngredient(m);
            }
            if (Bukkit.addRecipe(r, false)) {
                recipes.add(key);
                changed = true;
            } else {
                log.warning("items/config.yml, items." + item.id() + ": the recipe could not be added");
            }
        }
        if (changed) {
            Bukkit.updateRecipes();
        }
    }

    public List<NamespacedKey> recipes() {
        return List.copyOf(recipes);
    }
}
