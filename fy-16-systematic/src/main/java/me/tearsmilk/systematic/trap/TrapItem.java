package me.tearsmilk.systematic.trap;

import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The trap items and the escape item (Ливалка). They are known by an invisible mark, never by name or material: a plain
 * iron ingot is no trap, and a trap is no iron ingot anywhere (see {@link TrapListener}).
 */
public final class TrapItem {

    /** The mark of a trap. Items of the first version have only it: they are of the first kind. */
    public static final NamespacedKey MARK = new NamespacedKey("systematic", "trap");
    /** The id of the kind. */
    public static final NamespacedKey KIND = new NamespacedKey("systematic", "trap_type");
    /** The mark of the escape item. */
    public static final NamespacedKey ESCAPE = new NamespacedKey("systematic", "livalka");
    /** Traps share the grey cooldown picture in the hot bar when the cooldown is shared. */
    public static final NamespacedKey GROUP = new NamespacedKey("systematic", "trap");
    public static final NamespacedKey ESCAPE_GROUP = new NamespacedKey("systematic", "livalka");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final Supplier<Settings> settings;
    private final Supplier<Messages> messages;

    public TrapItem(Supplier<Settings> settings, Supplier<Messages> messages) {
        this.settings = settings;
        this.messages = messages;
    }

    public static boolean is(ItemStack item) {
        return item != null && !item.getType().isAir() && item.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    public static boolean isEscape(ItemStack item) {
        return item != null && !item.getType().isAir() && item.getPersistentDataContainer().has(ESCAPE, PersistentDataType.BYTE);
    }

    /** A trap or the escape item. */
    public static boolean ours(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        PersistentDataContainerView data = item.getPersistentDataContainer();
        return data.has(MARK, PersistentDataType.BYTE) || data.has(ESCAPE, PersistentDataType.BYTE);
    }

    /** The kind of a trap item; the first kind for one without (or with one no longer in the file); null for no trap. */
    public TrapType type(ItemStack item) {
        if (!is(item)) {
            return null;
        }
        Settings s = settings.get();
        TrapType t = s.type(item.getPersistentDataContainer().get(KIND, PersistentDataType.STRING));
        return t == null ? s.first() : t;
    }

    /** The cooldown group of a kind: all share one when the cooldown is shared. */
    public NamespacedKey group(TrapType t) {
        return settings.get().sharedCooldown() ? GROUP : new NamespacedKey("systematic", "trap_" + t.id());
    }

    public ItemStack create(TrapType type, int amount) {
        ItemStack item = new ItemStack(type.material(), Math.max(1, Math.min(64, amount)));
        item.editPersistentDataContainer(data -> {
            data.set(MARK, PersistentDataType.BYTE, (byte) 1);
            data.set(KIND, PersistentDataType.STRING, type.id());
        });
        return render(item);
    }

    public ItemStack createEscape(int amount) {
        ItemStack item = new ItemStack(settings.get().escape().material(), Math.max(1, Math.min(64, amount)));
        item.editPersistentDataContainer(data -> data.set(ESCAPE, PersistentDataType.BYTE, (byte) 1));
        return render(item);
    }

    /**
     * Name, lines, look and material as the files say now; the marks and the amount stay.
     *
     * @return the item to keep: another one when the material has changed; the same when it is none of ours
     */
    public ItemStack render(ItemStack item) {
        if (isEscape(item)) {
            return renderEscape(item);
        }
        TrapType t = type(item);
        if (t == null) {
            return item;
        }
        if (item.getType() != t.material()) {
            item = item.withType(t.material());
        }
        Messages m = messages.get();
        Shape shape = t.shape();
        String[] values = {"width", String.valueOf(shape.sizeX()), "length", String.valueOf(shape.sizeZ()), "height", String.valueOf(shape.sizeY()),
                "duration", String.valueOf(t.duration()), "cooldown", String.valueOf(t.cooldown())};
        String base = "types." + t.id() + ".";
        String name = m.raw(base + "name", m.raw("item.name", t.id()));
        List<String> lines = m.rawList(base + "lore");
        if (lines.isEmpty()) {
            lines = m.rawList("item.lore");
        }
        List<String> lore = lines;
        item.editMeta(meta -> {
            meta.customName(line(Messages.format(null, name, values)));
            meta.lore(lines(lore, values));
            meta.setEnchantmentGlintOverride(t.glow() ? Boolean.TRUE : null);
            meta.setItemModel(t.model());
            cooldown(meta, t.cooldown(), group(t));
        });
        return item;
    }

    private ItemStack renderEscape(ItemStack item) {
        Settings.Escape e = settings.get().escape();
        if (item.getType() != e.material()) {
            item = item.withType(e.material());
        }
        Messages m = messages.get();
        String[] values = {"chance", String.valueOf(e.chance()), "cooldown", String.valueOf(e.cooldown())};
        item.editMeta(meta -> {
            meta.customName(line(m.get("livalka.name", values)));
            meta.lore(lines(m.rawList("livalka.lore"), values));
            meta.setEnchantmentGlintOverride(e.glow() ? Boolean.TRUE : null);
            meta.setItemModel(e.model());
            if (meta instanceof FireworkMeta f) {
                f.clearEffects();
                f.setPower(1);
            }
            cooldown(meta, e.cooldown(), ESCAPE_GROUP);
        });
        return item;
    }

    private static List<Component> lines(List<String> raw, String[] values) {
        List<Component> out = new ArrayList<>();
        for (String r : raw) {
            out.add(line(Messages.format(null, r, values)));
        }
        return out;
    }

    private static Component line(String parsed) {
        return LEGACY.deserialize(parsed).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static void cooldown(ItemMeta meta, int seconds, NamespacedKey group) {
        UseCooldownComponent c = meta.getUseCooldown();
        c.setCooldownSeconds(Math.max(1, seconds));
        c.setCooldownGroup(group);
        meta.setUseCooldown(c);
    }
}
