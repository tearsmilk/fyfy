package me.tearsmilk.kitfy.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * So many pieces of one thing a player got, or still gets. It names the thing and does not hold it: a line of an
 * archived kit, or the tag of a bundle, from which the very same bundle can be made again.
 */
public final class Part {

    /** Which version of a kit; empty for a bundle. */
    public final String contents;
    public final int index;
    /** The tag of a bundle, empty for an item of a kit. */
    public final String bundle;
    public final int amount;

    private Part(String contents, int index, String bundle, int amount) {
        this.contents = contents;
        this.index = index;
        this.bundle = bundle;
        this.amount = amount;
    }

    public static Part item(String contents, int index, int amount) {
        return new Part(contents, index, "", amount);
    }

    public static Part bundle(String tag) {
        return new Part("", 0, tag, 1);
    }

    public Part with(int amount) {
        return new Part(contents, index, bundle, amount);
    }

    public boolean same(Part other) {
        return contents.equals(other.contents) && index == other.index && bundle.equals(other.bundle);
    }

    @Override
    public String toString() {
        return bundle.isEmpty() ? contents + "/" + index + "*" + amount : "!" + bundle;
    }

    public static String text(Collection<Part> parts) {
        List<String> out = new ArrayList<>();
        parts.forEach(p -> out.add(p.toString()));
        return String.join(";", out);
    }

    /** @throws RuntimeException when it is damaged */
    public static List<Part> read(String text) {
        List<Part> out = new ArrayList<>();
        for (String one : text.split(";")) {
            if (one.startsWith("!")) {
                out.add(bundle(one.substring(1)));
            } else if (!one.isEmpty()) {
                int slash = one.indexOf('/');
                int star = one.indexOf('*', slash);
                int amount = Integer.parseInt(one.substring(star + 1));
                if (amount <= 0) {
                    throw new IllegalArgumentException(one);
                }
                out.add(item(one.substring(0, slash), Integer.parseInt(one.substring(slash + 1, star)), amount));
            }
        }
        return out;
    }

    /** Takes parts out of a list; what is not in there is left alone. */
    static void remove(List<Part> from, Collection<Part> parts) {
        for (Part p : parts) {
            int rest = p.amount;
            for (int i = 0; i < from.size() && rest > 0; i++) {
                Part has = from.get(i);
                if (has.same(p)) {
                    int n = Math.min(rest, has.amount);
                    rest -= n;
                    if (n == has.amount) {
                        from.remove(i--);
                    } else {
                        from.set(i, has.with(has.amount - n));
                    }
                }
            }
        }
    }
}
