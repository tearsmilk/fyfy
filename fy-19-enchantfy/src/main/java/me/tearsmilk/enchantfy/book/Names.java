package me.tearsmilk.enchantfy.book;

import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Levels;
import me.tearsmilk.enchantfy.util.Messages;

import java.util.List;
import java.util.function.Supplier;

/** Names of enchantments and levels from the texts, raw (colours are done by Messages.format). */
public final class Names {

    private final Supplier<Messages> messages;

    public Names(Supplier<Messages> messages) {
        this.messages = messages;
    }

    public Messages messages() {
        return messages.get();
    }

    /** "Добыча" */
    public String name(EnchantType type) {
        return messages.get().raw("enchants." + type.id() + ".name", type.id());
    }

    /** "X", "1/4", "" for the whole mending: enchants.ID.level.N of the texts, otherwise the Roman number. */
    public String level(EnchantType type, int level) {
        String own = messages.get().raw("enchants." + type.id() + ".level." + level, null);
        return own != null ? own : Levels.roman(level);
    }

    /** "Добыча X", "Починка 1/4", "Починка" */
    public String full(EnchantType type, int level) {
        String l = level(type, level);
        return l.isEmpty() ? name(type) : name(type) + " " + l;
    }

    public List<String> description(EnchantType type) {
        return messages.get().rawList("enchants." + type.id() + ".description");
    }
}
