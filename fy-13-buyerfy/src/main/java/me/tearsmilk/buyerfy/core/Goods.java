package me.tearsmilk.buyerfy.core;

/** One thing the buyer takes, as the config describes it. Immutable, no Bukkit. */
public final class Goods {

    /** How an item is recognised. */
    public enum Match {
        /** The bare material: nothing that has a name, enchantments or data of another plugin. */
        PLAIN,
        /** An item of Nexo, Oraxen or ItemsAdder, by its id. */
        ID,
        /** A saved item: everything on it must be the same. */
        EXACT,
        /** A saved item: material and name. */
        NAME,
        /** A saved item: only the material, whatever is on it. */
        MATERIAL
    }

    public final String key;
    /** COAL, nexo:id, oraxen:id, itemsadder:space:id or saved:key. */
    public final String item;
    public final Match match;
    public final double min;
    public final double max;
    /** Normal goods: the section of the menu. Seasonal ones: the group they are mixed by. */
    public final String category;
    /** Per player and rotation (seasonal: week). -1 = as in the config, 0 = none. */
    public final int limit;
    public final int dayLimit;
    /** Empty = the one of the config. */
    public final String currency;
    public final double weight;
    /** In every rotation, or in every week. */
    public final boolean always;
    /** Seasonal: times the price, 0 = as in the config. */
    public final double factor;
    /** How many are a stack. */
    public final int stack;
    /** Another icon for the menu, empty = the item itself. */
    public final String icon;

    public Goods(String key, String item, Match match, double min, double max, String category, int limit, int dayLimit, String currency,
                 double weight, boolean always, double factor, int stack, String icon) {
        this.key = key;
        this.item = item;
        this.match = match;
        this.min = Math.min(min, max);
        this.max = Math.max(min, max);
        this.category = category;
        this.limit = limit;
        this.dayLimit = dayLimit;
        this.currency = currency;
        this.weight = weight;
        this.always = always;
        this.factor = factor;
        this.stack = Math.max(1, stack);
        this.icon = icon;
    }

    /** One line that {@link #read} understands: the goods of a week are kept with it. */
    public String line() {
        return String.join("|", key, item, match.name(), String.valueOf(min), String.valueOf(max), category, String.valueOf(limit), String.valueOf(dayLimit),
                currency, String.valueOf(weight), String.valueOf(always), String.valueOf(factor), String.valueOf(stack), icon);
    }

    public static Goods read(String line) {
        String[] f = line.split("\\|", -1);
        return new Goods(f[0], f[1], Match.valueOf(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4]), f[5], Integer.parseInt(f[6]), Integer.parseInt(f[7]),
                f[8], Double.parseDouble(f[9]), Boolean.parseBoolean(f[10]), Double.parseDouble(f[11]), Integer.parseInt(f[12]), f[13]);
    }
}
