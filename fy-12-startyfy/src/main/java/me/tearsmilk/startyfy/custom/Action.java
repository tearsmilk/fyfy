package me.tearsmilk.startyfy.custom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One step after a click, written as a line: "close", "menu: help", "back", "refresh", "next-page", "prev-page",
 * "player: spawn", "console: give {player} cake", "message: &aHello", "broadcast: ...", "sound: entity.player.levelup 1 1",
 * "title: Big | small", "actionbar: ...", "warp: shop", "home: base", "take-money: 100", "give-money: 100",
 * "take-amethysts: 5", "give-amethysts: 5", "take-credits: 50", "give-credits: 50", "group: vip 30d" (the group command of
 * modules/custom.yml from the console), "delay: 20" (ticks, the next steps wait). A take that fails stops the row. "[close]" and "[player] spawn" work too.
 */
public final class Action {

    public enum Type {
        CLOSE(false), MENU(true), BACK(false), REFRESH(false), NEXT_PAGE(false), PREV_PAGE(false), PLAYER(true), CONSOLE(true),
        MESSAGE(true), BROADCAST(true), SOUND(true), TITLE(true), ACTIONBAR(true), WARP(true), HOME(false),
        TAKE_MONEY(true), GIVE_MONEY(true), TAKE_AMETHYSTS(true), GIVE_AMETHYSTS(true), TAKE_CREDITS(true), GIVE_CREDITS(true),
        GROUP(true), DELAY(true);

        final boolean needs;

        Type(boolean needs) {
            this.needs = needs;
        }
    }

    private static final Map<String, Type> NAMES = new HashMap<>();

    static {
        String[][] names = {{"CLOSE", "close"}, {"MENU", "menu", "open", "open-menu"}, {"BACK", "back"}, {"REFRESH", "refresh", "update"},
                {"NEXT_PAGE", "next-page", "next"}, {"PREV_PAGE", "prev-page", "previous-page", "prev", "previous"},
                {"PLAYER", "player", "command", "cmd"}, {"CONSOLE", "console"}, {"MESSAGE", "message", "msg", "tell"},
                {"BROADCAST", "broadcast"}, {"SOUND", "sound"}, {"TITLE", "title"}, {"ACTIONBAR", "actionbar", "action-bar"},
                {"WARP", "warp"}, {"HOME", "home"}, {"TAKE_MONEY", "take-money"}, {"GIVE_MONEY", "give-money"},
                {"TAKE_AMETHYSTS", "take-amethysts", "take-rubies"}, {"GIVE_AMETHYSTS", "give-amethysts", "give-rubies"},
                {"TAKE_CREDITS", "take-credits"}, {"GIVE_CREDITS", "give-credits"}, {"GROUP", "group", "give-group", "buy-group"},
                {"DELAY", "delay", "wait"}};
        for (String[] n : names) {
            for (int i = 1; i < n.length; i++) {
                NAMES.put(n[i], Type.valueOf(n[0]));
            }
        }
    }

    public final Type type;
    /** What follows the name, trimmed; "" when nothing. */
    public final String arg;
    /** Money, amethysts, ticks. */
    public final double number;

    Action(Type type, String arg, double number) {
        this.type = type;
        this.arg = arg;
        this.number = number;
    }

    /** @throws IllegalArgumentException with what is wrong */
    public static Action parse(String line) {
        String text = line == null ? "" : line.trim();
        String name;
        String arg;
        if (text.startsWith("[") && text.indexOf(']') > 0) {
            name = text.substring(1, text.indexOf(']'));
            arg = text.substring(text.indexOf(']') + 1).trim();
        } else {
            int colon = text.indexOf(':');
            int space = text.indexOf(' ');
            int split = colon < 0 ? space : space < 0 ? colon : Math.min(colon, space);
            name = split < 0 ? text : text.substring(0, split);
            arg = split < 0 ? "" : text.substring(split + 1).trim();
            if (split >= 0 && split == space && arg.startsWith(":")) { // "menu : help"
                arg = arg.substring(1).trim();
            }
        }
        Type type = NAMES.get(name.trim().toLowerCase(Locale.ROOT).replace('_', '-'));
        if (type == null) {
            throw new IllegalArgumentException("unknown action: " + line);
        }
        if (arg.length() >= 2 && (arg.startsWith("\"") && arg.endsWith("\"") || arg.startsWith("'") && arg.endsWith("'"))) {
            arg = arg.substring(1, arg.length() - 1);
        }
        if (type.needs && arg.isEmpty()) {
            throw new IllegalArgumentException("nothing after " + name + ": " + line);
        }
        if (type == Type.PLAYER || type == Type.CONSOLE) {
            arg = arg.startsWith("/") ? arg.substring(1) : arg;
        }
        double number = 0;
        switch (type) {
            case TAKE_MONEY:
            case GIVE_MONEY:
                number = positive(arg, line, false);
                break;
            case TAKE_AMETHYSTS:
            case GIVE_AMETHYSTS:
            case TAKE_CREDITS:
            case GIVE_CREDITS:
                number = positive(arg, line, true);
                break;
            case DELAY:
                number = positive(arg, line, true);
                if (number > 72000) {
                    throw new IllegalArgumentException("a delay is in ticks, at most 72000 (an hour): " + line);
                }
                break;
            case MENU:
                arg = arg.toLowerCase(Locale.ROOT);
                break;
            default:
                break;
        }
        return new Action(type, arg, number);
    }

    private static double positive(String arg, String line, boolean whole) {
        try {
            double d = Double.parseDouble(arg.replace(',', '.').replace(" ", ""));
            if (!(d > 0) || Double.isInfinite(d) || d > 1e12 || whole && d != Math.rint(d)) {
                throw new NumberFormatException();
            }
            return d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("needs a " + (whole ? "whole " : "") + "number above 0: " + line);
        }
    }

    /** It takes a price: the actions after it are the reward and run only when it worked. */
    boolean takes() {
        return type == Type.TAKE_MONEY || type == Type.TAKE_AMETHYSTS || type == Type.TAKE_CREDITS;
    }

    /** A list from the file, see {@link Condition#lines}; wrong lines go to bad and are left out. */
    public static List<Action> list(Object raw, Consumer<String> bad) {
        List<String> lines = Condition.lines(raw);
        if (lines.isEmpty()) {
            return Collections.emptyList();
        }
        List<Action> out = new ArrayList<>();
        for (String line : lines) {
            try {
                out.add(parse(line));
            } catch (IllegalArgumentException e) {
                bad.accept(e.getMessage());
            }
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public String toString() {
        return type.name().toLowerCase(Locale.ROOT).replace('_', '-') + (arg.isEmpty() ? "" : ": " + arg);
    }
}
