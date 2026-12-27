package me.tearsmilk.buyerfy.util;

import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Menu icons without the extra lines the game adds by itself: the contents of a bundle with its bar, the song of a disc,
 * effects of a potion, patterns of a banner and the like. Name and lore stay. On Paper 26.x through the data component
 * tooltip_display (by reflection, nothing of it is needed to build), else with the item flag of 1.20.5+; older servers
 * show what they show.
 */
public final class Tooltips {

    /** Parts of the tooltip that are hidden; names the server does not know are skipped. */
    private static final String[] HIDDEN = {"BUNDLE_CONTENTS", "JUKEBOX_PLAYABLE", "POTION_CONTENTS", "BANNER_PATTERNS", "BASE_COLOR", "FIREWORKS", "FIREWORK_EXPLOSION",
            "STORED_ENCHANTMENTS", "ENCHANTMENTS", "ATTRIBUTE_MODIFIERS", "DYED_COLOR", "TRIM", "INSTRUMENT", "MAP_ID", "CONTAINER", "POT_DECORATIONS",
            "CHARGED_PROJECTILES", "SUSPICIOUS_STEW_EFFECTS", "OMINOUS_BOTTLE_AMPLIFIER", "WRITTEN_BOOK_CONTENT", "UNBREAKABLE", "CAN_BREAK", "CAN_PLACE_ON"};

    private static boolean tried;
    private static Method setData;
    private static Object type;
    private static Object value;
    private static ItemFlag flag;

    private Tooltips() {}

    private static synchronized void init(Logger log) {
        if (tried) {
            return;
        }
        tried = true;
        try {
            Class<?> types = Class.forName("io.papermc.paper.datacomponent.DataComponentTypes");
            Class<?> component = Class.forName("io.papermc.paper.datacomponent.DataComponentType");
            Class<?> display = Class.forName("io.papermc.paper.datacomponent.item.TooltipDisplay");
            Class<?> builder = Class.forName("io.papermc.paper.datacomponent.item.TooltipDisplay$Builder");
            Set<Object> hidden = new LinkedHashSet<>();
            for (String name : HIDDEN) {
                try {
                    hidden.add(types.getField(name).get(null));
                } catch (NoSuchFieldException ignored) {
                    // not on this version
                }
            }
            Object b = display.getMethod("tooltipDisplay").invoke(null);
            b = builder.getMethod("hiddenComponents", Set.class).invoke(b, hidden);
            value = builder.getMethod("build").invoke(b);
            type = types.getField("TOOLTIP_DISPLAY").get(null);
            setData = ItemStack.class.getMethod("setData", Class.forName("io.papermc.paper.datacomponent.DataComponentType$Valued"), Object.class);
            if (!component.isInstance(type)) {
                throw new ClassCastException("TOOLTIP_DISPLAY");
            }
            if (log != null) {
                log.info("Menu icons: the extra lines of the game are hidden through tooltip_display (" + hidden.size() + " parts)");
            }
            return;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            setData = null;
        }
        try {
            flag = ItemFlag.valueOf("HIDE_ADDITIONAL_TOOLTIP");
        } catch (IllegalArgumentException e) {
            flag = null;
        }
    }

    /** The same item, its extra lines hidden where the server can do it. */
    public static ItemStack hide(ItemStack item, Logger log) {
        if (item == null) {
            return null;
        }
        init(log);
        if (setData != null) {
            try {
                setData.invoke(item, type, value);
                return item;
            } catch (ReflectiveOperationException | RuntimeException e) {
                // falls back to the flag
            }
        }
        if (flag != null) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.addItemFlags(flag);
                item.setItemMeta(meta);
            }
        }
        return item;
    }
}
