package me.tearsmilk.enchantfy.anvil;

import me.tearsmilk.enchantfy.book.Books;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Fusion;
import me.tearsmilk.enchantfy.enchant.Kind;
import me.tearsmilk.enchantfy.item.Gear;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/** What the anvil does with two things when one of them is our book. */
public final class AnvilRules {

    public enum Act {
        /** None of ours: the game decides. */
        VANILLA,
        /** Ours, but not allowed: no result. */
        REFUSE,
        /** Two equal books: the level is rolled when the result is taken. */
        FUSE,
        /** A book goes on an item. */
        APPLY
    }

    /** @param result what the anvil shows: a preview for FUSE, the item for APPLY */
    public record Decision(Act act, EnchantType type, int level, ItemStack result, String why) {

        static Decision of(Act act) {
            return new Decision(act, null, 0, null, "");
        }

        static Decision refuse(String why) {
            return new Decision(Act.REFUSE, null, 0, null, why);
        }

        public boolean ours() {
            return act != Act.VANILLA;
        }
    }

    public interface Settings {
        boolean respectConflicts();
    }

    private final Books books;
    private final Gear gear;
    private final Settings settings;

    public AnvilRules(Books books, Gear gear, Settings settings) {
        this.books = books;
        this.gear = gear;
        this.settings = settings;
    }

    private static boolean empty(ItemStack i) {
        return i == null || i.getType().isAir() || i.getAmount() <= 0;
    }

    public Decision decide(ItemStack left, ItemStack right) {
        boolean lo = books.isOurs(left);
        boolean ro = books.isOurs(right);
        if (!lo && !ro) {
            return Decision.of(Act.VANILLA);
        }
        if (books.isPreview(left) || books.isPreview(right)) {
            return Decision.refuse("preview");
        }
        if (empty(left) || empty(right)) {
            return Decision.refuse("alone"); // no renaming of our books: their look is ours
        }
        if (lo && ro) {
            Books.Book a = books.read(left);
            Books.Book b = books.read(right);
            if (a == null || b == null) {
                return Decision.refuse("unknown");
            }
            if (!a.type().equals(b.type())) {
                return Decision.refuse("different");
            }
            if (a.level() != b.level()) {
                return Decision.refuse("levels");
            }
            if (!Fusion.possible(a.type(), a.level())) {
                return Decision.refuse("top");
            }
            if (left.getAmount() != 1 || right.getAmount() != 1) {
                return Decision.refuse("stack");
            }
            return new Decision(Act.FUSE, a.type(), a.level(), books.preview(a.type(), a.level()), "");
        }
        if (lo) {
            return Decision.refuse("book-left");
        }
        // an item on the left, our book on the right
        if (left.getType() == Material.ENCHANTED_BOOK || left.getType() == Material.BOOK) {
            return Decision.refuse("vanilla-book");
        }
        if (left.getAmount() != 1 || right.getAmount() != 1) {
            return Decision.refuse("stack");
        }
        Books.Book b = books.read(right);
        if (b == null) {
            return Decision.refuse("unknown");
        }
        EnchantType t = b.type();
        if (!t.applicable(b.level())) {
            return Decision.refuse("parts");
        }
        if (!t.fits(left)) {
            return Decision.refuse("item");
        }
        if (Gear.has(left, Enchantment.VANISHING_CURSE)) {
            return Decision.refuse("vanishing");
        }
        if (gear.level(left, t) >= b.level()) {
            return Decision.refuse("lower");
        }
        if (t.kind() != Kind.CUSTOM && settings.respectConflicts()) {
            for (Map.Entry<Enchantment, Integer> e : left.getEnchantments().entrySet()) {
                if (!e.getKey().equals(t.vanilla()) && e.getKey().conflictsWith(t.vanilla())) {
                    return Decision.refuse("conflict");
                }
            }
        }
        return new Decision(Act.APPLY, t, b.level(), gear.with(left, t, b.level()), "");
    }
}
