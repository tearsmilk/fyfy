package me.tearsmilk.startyfy.custom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One condition of a menu item, written as a line: "permission: vip.kit", "group: vip", "has-group: vip" (any of his groups), "money: 1000", "amethysts: 10",
 * "credits: 5", "clan", "title", "next-page", "prev-page", "{balance} >= 500", "{world} == world_nether". "!" or "not "
 * in front turns it round. No Bukkit: what it asks goes through {@link Subject}.
 */
public final class Condition {

    /** What a condition may ask about the player who looks at the menu. */
    public interface Subject {
        boolean permission(String node);

        /** In this group or a higher one. */
        boolean group(String group);

        /** Has this group at all (Yumi), whatever group is shown. */
        boolean hasGroup(String group);

        double money();

        long amethysts();

        long credits();

        boolean clan();

        boolean title();

        /** {words} and %placeholders% filled in. */
        String fill(String text);

        /** 0 = the first page. */
        int page();

        int pages();
    }

    enum Kind { PERMISSION, GROUP, HAS_GROUP, MONEY, AMETHYSTS, CREDITS, CLAN, TITLE, NEXT_PAGE, PREV_PAGE, COMPARE }

    private static final Pattern COMPARE = Pattern.compile("^(.+?)\\s*(>=|<=|==|!=|=|>|<)\\s*(.*)$");
    private static final Pattern COLOR = Pattern.compile("(?i)\u00a7[0-9a-fk-orx]");

    final Kind kind;
    final boolean not;
    final String arg;
    final String op;
    final String right;
    final double number;

    private Condition(Kind kind, boolean not, String arg, String op, String right, double number) {
        this.kind = kind;
        this.not = not;
        this.arg = arg;
        this.op = op;
        this.right = right;
        this.number = number;
    }

    /** @throws IllegalArgumentException with what is wrong */
    public static Condition parse(String line) {
        String text = line == null ? "" : line.trim();
        boolean not = false;
        while (text.startsWith("!") || text.toLowerCase(Locale.ROOT).startsWith("not ")) {
            not = !not;
            text = text.substring(text.startsWith("!") ? 1 : 4).trim();
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("empty condition");
        }
        if (text.startsWith("{") || text.startsWith("%")) {
            Matcher m = COMPARE.matcher(text);
            if (!m.matches()) {
                throw new IllegalArgumentException("a comparison needs >=, <=, >, <, == or !=: " + line);
            }
            String op = m.group(2).equals("=") ? "==" : m.group(2);
            return new Condition(Kind.COMPARE, not, m.group(1).trim(), op, unquote(m.group(3).trim()), 0);
        }
        int colon = text.indexOf(':');
        String key = (colon < 0 ? text : text.substring(0, colon)).trim().toLowerCase(Locale.ROOT).replace('_', '-');
        String value = colon < 0 ? "" : unquote(text.substring(colon + 1).trim());
        if (key.startsWith("no-")) { // no-clan, no-title
            not = !not;
            key = key.substring(3);
        }
        switch (key) {
            case "permission":
            case "perm":
                return new Condition(Kind.PERMISSION, not, need(value, line), null, null, 0);
            case "group":
            case "rank":
                return new Condition(Kind.GROUP, not, need(value, line).toLowerCase(Locale.ROOT), null, null, 0);
            case "has-group":
            case "in-group":
                return new Condition(Kind.HAS_GROUP, not, need(value, line).toLowerCase(Locale.ROOT), null, null, 0);
            case "money":
            case "balance":
                return new Condition(Kind.MONEY, not, value, null, null, amount(value, line));
            case "amethysts":
            case "rubies":
                return new Condition(Kind.AMETHYSTS, not, value, null, null, amount(value, line));
            case "credits":
                return new Condition(Kind.CREDITS, not, value, null, null, amount(value, line));
            case "clan":
                return new Condition(Kind.CLAN, not ^ no(value), null, null, null, 0);
            case "title":
                return new Condition(Kind.TITLE, not ^ no(value), null, null, null, 0);
            case "next-page":
            case "has-next-page":
                return new Condition(Kind.NEXT_PAGE, not ^ no(value), null, null, null, 0);
            case "prev-page":
            case "previous-page":
            case "has-prev-page":
                return new Condition(Kind.PREV_PAGE, not ^ no(value), null, null, null, 0);
            default:
                throw new IllegalArgumentException("unknown condition: " + line);
        }
    }

    private static String need(String value, String line) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException("nothing after the colon: " + line);
        }
        return value;
    }

    private static double amount(String value, String line) {
        try {
            double d = Double.parseDouble(value.replace(',', '.'));
            if (d < 0 || Double.isNaN(d) || Double.isInfinite(d)) {
                throw new NumberFormatException();
            }
            return d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("needs a number: " + line);
        }
    }

    /** "clan: false" means without a clan. */
    private static boolean no(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        return v.equals("false") || v.equals("no") || v.equals("off");
    }

    private static String unquote(String s) {
        return s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("'") && s.endsWith("'")) ? s.substring(1, s.length() - 1) : s;
    }

    public boolean test(Subject s) {
        return not != yes(s);
    }

    private boolean yes(Subject s) {
        switch (kind) {
            case PERMISSION:
                return s.permission(arg);
            case GROUP:
                return s.group(arg);
            case HAS_GROUP:
                return s.hasGroup(arg);
            case MONEY:
                return s.money() + 1e-9 >= number;
            case AMETHYSTS:
                return s.amethysts() >= number;
            case CREDITS:
                return s.credits() >= number;
            case CLAN:
                return s.clan();
            case TITLE:
                return s.title();
            case NEXT_PAGE:
                return s.page() + 1 < s.pages();
            case PREV_PAGE:
                return s.page() > 0;
            default:
                return compare(s.fill(arg), op, s.fill(right));
        }
    }

    /** Numbers as numbers ("1,250" and "1 250" too), everything else as text without colours and case. */
    static boolean compare(String left, String op, String right) {
        Double a = number(left);
        Double b = number(right);
        if (a != null && b != null) {
            int c = Double.compare(a, b);
            switch (op) {
                case ">=":
                    return c >= 0;
                case "<=":
                    return c <= 0;
                case ">":
                    return c > 0;
                case "<":
                    return c < 0;
                case "!=":
                    return c != 0;
                default:
                    return c == 0;
            }
        }
        boolean same = plain(left).equalsIgnoreCase(plain(right));
        return op.equals("==") ? same : op.equals("!=") && !same;
    }

    private static String plain(String s) {
        return COLOR.matcher(s == null ? "" : s).replaceAll("").trim();
    }

    static Double number(String s) {
        String t = plain(s).replace(" ", "").replace("\u00a0", "").replace("\u202f", "").replace(",", "");
        if (t.isEmpty() || !t.matches("[-+]?\\d*\\.?\\d+")) {
            return null;
        }
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** All of them hold; an empty list always does. */
    public static boolean all(List<Condition> list, Subject s) {
        for (Condition c : list) {
            if (!c.test(s)) {
                return false;
            }
        }
        return true;
    }

    /** A list from the file: lines, or "key: value" pairs that YAML made into maps; one line alone works too. */
    public static List<Condition> list(Object raw, Consumer<String> bad) {
        List<String> lines = lines(raw);
        if (lines.isEmpty()) {
            return Collections.emptyList();
        }
        List<Condition> out = new ArrayList<>();
        for (String line : lines) {
            try {
                out.add(parse(line));
            } catch (IllegalArgumentException e) {
                bad.accept(e.getMessage());
            }
        }
        return out;
    }

    /** Lines of a list in the file: a "- key: value" element is a map for YAML and becomes the line "key: value" again. */
    static List<String> lines(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                out.addAll(lines(o));
            }
        } else if (raw instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
                out.add(e.getKey() + (e.getValue() == null ? "" : ": " + e.getValue()));
            }
        } else if (raw instanceof org.bukkit.configuration.ConfigurationSection) {
            org.bukkit.configuration.ConfigurationSection s = (org.bukkit.configuration.ConfigurationSection) raw;
            for (String k : s.getKeys(false)) {
                Object v = s.get(k);
                out.add(k + (v == null ? "" : ": " + v));
            }
        } else {
            String s = String.valueOf(raw).trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }
}
