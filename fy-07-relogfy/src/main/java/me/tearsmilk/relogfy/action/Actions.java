package me.tearsmilk.relogfy.action;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.hook.Hooks;
import me.tearsmilk.relogfy.util.Compat;
import me.tearsmilk.relogfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Runs the "[type] text" lines of the config. */
public final class Actions {

    private static final List<String> TYPES = Arrays.asList("console", "player", "message", "broadcast", "actionbar",
            "title", "sound", "potion", "money");
    private static final Pattern AMOUNT = Pattern.compile("\\+?\\d+(\\.\\d+)?|-\\d+(\\.\\d+)?%?");

    private final RelogFyPlugin plugin;

    public Actions(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @return what is wrong with a line of the config, null when it can be run */
    static String problem(String line) {
        String text = line.trim();
        int end = text.indexOf(']');
        if (!text.startsWith("[") || end < 0) {
            return "it must start with [type]";
        }
        String type = text.substring(1, end).trim().toLowerCase(Locale.ROOT);
        if (type.startsWith("opponent:")) {
            type = type.substring("opponent:".length()).trim();
        }
        String[] body = text.substring(end + 1).trim().split("\\s+");
        if (!TYPES.contains(type)) {
            return "unknown type [" + type + "]";
        }
        if (body[0].isEmpty()) {
            return "nothing after [" + type + "]";
        }
        if (type.equals("money") && !body[0].contains("{") && !body[0].startsWith("%") && !AMOUNT.matcher(body[0]).matches()) {
            return "not an amount of money: " + body[0];
        }
        return null;
    }

    /** Tells about typos when the files are read, not in the middle of the first fight. */
    public void check(String path, List<String> lines) {
        for (String line : lines) {
            String problem = problem(line);
            if (problem == null && line.contains("potion]")) {
                String effect = line.substring(line.indexOf(']') + 1).trim().split("\\s+")[0];
                problem = !effect.contains("{") && !effect.contains("%") && Compat.effect(effect) == null ? "unknown potion effect " + effect : null;
            }
            if (problem != null) {
                plugin.getLogger().warning("config.yml: " + path + ": " + problem + " in \"" + line + "\"");
            }
        }
    }

    /**
     * @param self     the player the event is about; null when he is offline
     * @param opponent may be null
     * @param values   {placeholder}, value pairs
     */
    public void run(List<String> lines, Player self, UUID opponent, String[] values) {
        run(lines, self, null, opponent, values);
    }

    /** @param absent whose placeholders to use when he is offline; {x} {y} {z} {world} are then in the values, see {@link #place} */
    public void run(List<String> lines, Player self, UUID absent, UUID opponent, String[] values) {
        for (String line : lines) {
            String text = line.trim();
            int end = text.indexOf(']');
            if (!text.startsWith("[") || end < 0) {
                plugin.getLogger().warning("Not an action, it must start with [type]: " + line);
                continue;
            }
            String type = text.substring(1, end).trim().toLowerCase(Locale.ROOT);
            String body = text.substring(end + 1).trim();
            Player target = self;
            if (type.startsWith("opponent:")) {
                type = type.substring("opponent:".length()).trim();
                target = opponent == null ? null : Bukkit.getPlayer(opponent);
                if (target == null) {
                    continue; // he is not here, nobody to act on
                }
            }
            String kind = type;
            Player who = target;
            if (who == null) {
                if (kind.equals("console") || kind.equals("broadcast")) {
                    OfflinePlayer owner = absent == null ? null : Bukkit.getOfflinePlayer(absent);
                    execute(kind, null, Hooks.placeholders(owner, replace(body, values)));
                }
            } else {
                plugin.sched().run(who, () -> execute(kind, who, fill(who, body, values)));
            }
        }
    }

    /** The place as {placeholder}, value pairs, added to those given. */
    public static String[] place(Location at, String... values) {
        String[] out = Arrays.copyOf(values, values.length + 8);
        System.arraycopy(new String[] {"x", String.valueOf(at.getBlockX()), "y", String.valueOf(at.getBlockY()),
                "z", String.valueOf(at.getBlockZ()), "world", at.isWorldLoaded() ? at.getWorld().getName() : "?"}, 0, out, values.length, 8);
        return out;
    }

    static String replace(String body, String[] values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            body = body.replace("{" + values[i] + "}", values[i + 1]);
        }
        return body;
    }

    private static String fill(Player who, String body, String[] values) {
        return Hooks.placeholders(who, replace(body, place(who.getLocation(), values)));
    }

    private void execute(String type, Player who, String body) {
        switch (type) {
            case "console": {
                String command = strip(body);
                plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
                break;
            }
            case "broadcast":
                plugin.broadcast(Messages.format(null, body));
                break;
            case "player":
                who.performCommand(strip(body));
                break;
            case "message":
                who.sendMessage(Messages.format(who, body));
                break;
            case "actionbar":
                Compat.actionBar(who, Messages.format(who, body));
                break;
            case "sound":
                Compat.sound(who, body);
                break;
            case "title": {
                String[] p = body.split("\\|", -1);
                who.sendTitle(Messages.format(who, p[0]), p.length > 1 ? Messages.format(who, p[1]) : "",
                        number(p, 2, 5), number(p, 3, 30), number(p, 4, 10));
                break;
            }
            case "potion": {
                String[] p = body.split("\\s+");
                PotionEffectType effect = Compat.effect(p[0]);
                if (effect == null) {
                    plugin.getLogger().warning("Unknown potion effect in an action: " + p[0]);
                } else {
                    who.addPotionEffect(new PotionEffect(effect, number(p, 2, 10) * 20, Math.max(0, number(p, 1, 1) - 1)));
                }
                break;
            }
            case "money": {
                String[] p = body.split("\\s+");
                String currency = p.length > 1 ? p[1] : null;
                if (p[0].startsWith("-")) {
                    plugin.money().take(who, p[0].substring(1), currency);
                } else {
                    try {
                        plugin.money().give(who, Double.parseDouble(p[0].replace("+", "")), currency);
                    } catch (NumberFormatException e) {
                        plugin.getLogger().warning("Not an amount of money in an action: " + p[0]);
                    }
                }
                break;
            }
            default:
                plugin.getLogger().warning("Unknown action type [" + type + "]");
        }
    }

    private static String strip(String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }

    private static int number(String[] parts, int index, int def) {
        try {
            return parts.length > index ? Integer.parseInt(parts[index].trim()) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
