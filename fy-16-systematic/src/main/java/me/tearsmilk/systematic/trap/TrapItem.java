package me.tearsmilk.systematic.trap;

import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The trap as an item. It is known by an invisible mark, never by its name or material: a plain iron ingot is no trap,
 * and a trap is no iron ingot anywhere (see {@link TrapListener}).
 */
public final class TrapItem {

    /** The mark. */
    public static final NamespacedKey MARK = new NamespacedKey("systematic", "trap");
    /** Items with it share the grey cooldown picture in the hot bar. */
    public static final NamespacedKey GROUP = new NamespacedKey("systematic", "trap");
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

    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(settings.get().itemMaterial(), Math.max(1, Math.min(64, amount)));
        item.editPersistentDataContainer(data -> data.set(MARK, PersistentDataType.BYTE, (byte) 1));
        return render(item);
    }

    /**
     * Name, lines, look and material as the files say now; the mark and the amount stay.
     *
     * @return the item to keep: another one when the material has changed
     */
    public ItemStack render(ItemStack item) {
        Settings s = settings.get();
        if (item.getType() != s.itemMaterial()) {
            item = item.withType(s.itemMaterial());
        }
        Messages m = messages.get();
        Shape shape = s.shape();
        String[] values = {"width", String.valueOf(shape.sizeX()), "length", String.valueOf(shape.sizeZ()), "height", String.valueOf(shape.sizeY()),
                "duration", String.valueOf(s.duration()), "cooldown", String.valueOf(s.cooldown())};
        item.editMeta(meta -> {
            meta.customName(line(m.get("item.name", values)));
            List<Component> lore = new ArrayList<>();
            for (String raw : m.rawList("item.lore")) {
                lore.add(line(Messages.format(null, raw, values)));
            }
            meta.lore(lore);
            meta.setEnchantmentGlintOverride(s.glow() ? Boolean.TRUE : null);
            meta.setItemModel(s.model());
            cooldown(meta, s.cooldown());
        });
        return item;
    }

    private static Component line(String parsed) {
        return LEGACY.deserialize(parsed).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static void cooldown(ItemMeta meta, int seconds) {
        UseCooldownComponent c = meta.getUseCooldown();
        c.setCooldownSeconds(Math.max(1, seconds));
        c.setCooldownGroup(GROUP);
        meta.setUseCooldown(c);
    }
}
