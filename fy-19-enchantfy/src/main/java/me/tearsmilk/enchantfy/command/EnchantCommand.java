package me.tearsmilk.enchantfy.command;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** /enchant (/ench). Parts of the plugin put their own words here with register() and root(). */
public final class EnchantCommand implements TabExecutor {

    /** What a word does. @param args what comes after the word */
    public interface Sub {
        void run(CommandSender sender, String[] args);

        default List<String> tab(CommandSender sender, String[] args) {
            return List.of();
        }
    }

    private record Word(String permission, Sub sub) {}

    private final EnchantFyPlugin plugin;
    private final Map<String, Word> words = new LinkedHashMap<>();
    private Sub root;

    public EnchantCommand(EnchantFyPlugin plugin) {
        this.plugin = plugin;
        root = (s, a) -> help(s);
        register("help", "enchantfy.use", (s, a) -> help(s));
        register("admin", "enchantfy.admin", (s, a) -> plugin.messages().send(s, "command.soon"));
        register("give", "enchantfy.admin", new Give());
        register("reload", "enchantfy.admin", (s, a) -> plugin.messages().send(s, plugin.reloadAll() ? "command.reloaded" : "command.reload-errors"));
    }

    /** A word after /enchant; the same word again replaces it. @param permission null = anyone */
    public void register(String word, String permission, Sub sub) {
        words.put(word.toLowerCase(Locale.ROOT), new Word(permission, sub));
    }

    /** What /enchant alone does (the info menu). */
    public void root(Sub sub) {
        root = sub;
    }

    private void help(CommandSender s) {
        plugin.messages().sendList(s, "command.help");
        if (s.hasPermission("enchantfy.admin")) {
            plugin.messages().sendList(s, "command.admin-help");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            root.run(sender, args);
            return true;
        }
        Word w = words.get(args[0].toLowerCase(Locale.ROOT));
        if (w == null) {
            help(sender);
            return true;
        }
        if (w.permission() != null && !sender.hasPermission(w.permission())) {
            plugin.messages().send(sender, "command.no-permission");
            return true;
        }
        w.sub().run(sender, Arrays.copyOfRange(args, 1, args.length));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return words.entrySet().stream().filter(e -> e.getValue().permission() == null || sender.hasPermission(e.getValue().permission()))
                    .map(Map.Entry::getKey).filter(k -> k.startsWith(args[0].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        }
        Word w = words.get(args[0].toLowerCase(Locale.ROOT));
        if (w == null || w.permission() != null && !sender.hasPermission(w.permission())) {
            return List.of();
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        String last = rest[rest.length - 1].toLowerCase(Locale.ROOT);
        return w.sub().tab(sender, rest).stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(last)).collect(Collectors.toList());
    }

    /** give <player> <enchant> <level> [amount] */
    private final class Give implements Sub {

        @Override
        public void run(CommandSender s, String[] a) {
            if (a.length < 3) {
                plugin.messages().sendList(s, "command.admin-help");
                return;
            }
            Player to = Bukkit.getPlayerExact(a[0]);
            if (to == null) {
                plugin.messages().send(s, "command.no-player", "player", a[0]);
                return;
            }
            EnchantType t = plugin.registry().get(a[1]);
            if (t == null) {
                plugin.messages().send(s, "command.no-enchant", "enchant", a[1], "list", String.join(", ", plugin.registry().ids()));
                return;
            }
            int level = level(t, a[2]);
            if (!t.valid(level)) {
                plugin.messages().send(s, "command.no-level", "enchant", plugin.names().name(t), "list", t.steps().stream().map(String::valueOf).collect(Collectors.joining(", ")));
                return;
            }
            int amount = 1;
            if (a.length > 3) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(a[3])));
                } catch (NumberFormatException e) {
                    amount = 1;
                }
            }
            for (int i = 0; i < amount; i++) {
                ItemStack book = plugin.books().create(t, level);
                to.getInventory().addItem(book).values().forEach(x -> to.getWorld().dropItem(to.getLocation(), x));
            }
            String shown = plugin.names().level(t, level);
            plugin.messages().send(s, "command.gave", "player", to.getName(), "enchant", plugin.names().name(t), "level", shown, "amount", String.valueOf(amount));
            if (s != to) {
                plugin.messages().send(to, "command.got", "enchant", plugin.names().name(t), "level", shown);
            }
        }

        @Override
        public List<String> tab(CommandSender s, String[] a) {
            if (a.length == 1) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList());
            }
            if (a.length == 2) {
                return plugin.registry().ids();
            }
            if (a.length == 3) {
                EnchantType t = plugin.registry().get(a[1]);
                List<String> out = new ArrayList<>();
                if (t != null) {
                    t.steps().forEach(x -> out.add(String.valueOf(x)));
                }
                return out;
            }
            return a.length == 4 ? List.of("1", "16", "64") : List.of();
        }
    }

    /** "3", "III", "max", "full" */
    static int level(EnchantType t, String raw) {
        String w = raw.trim().toLowerCase(Locale.ROOT);
        if (w.equals("max") || w.equals("full")) {
            return t.max();
        }
        if (w.equals("min")) {
            return t.min();
        }
        try {
            return Integer.parseInt(w);
        } catch (NumberFormatException e) {
            for (int s : t.steps()) {
                if (me.tearsmilk.enchantfy.enchant.Levels.roman(s).equalsIgnoreCase(w)) {
                    return s;
                }
            }
            return -1;
        }
    }
}
