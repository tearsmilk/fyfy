package me.tearsmilk.auctionfy.command;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.command.SellArgs.Sell;
import me.tearsmilk.auctionfy.core.Lot;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /ah and /фр */
public final class AuctionCommand implements TabExecutor {

    private static final List<String> WORDS = List.of("help", "sell", "search", "player", "sound", "hist");
    private static final List<String> ADMIN = List.of("remove", "reload");
    private static final String PATH = "command.";

    private final AuctionFyPlugin plugin;

    public AuctionCommand(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String path, String... values) {
        plugin.tell(s, PATH + path, null, 0, values);
    }

    /** A refusal: the text and the sound for it. */
    private void no(CommandSender s, String path, String... values) {
        say(s, path, values);
        if (s instanceof Player p) {
            plugin.sound(p, "refused");
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (what.equals("admin")) {
            admin(s, label, a);
            return true;
        }
        if (!(s instanceof Player p)) {
            say(s, "only-players");
            return true;
        }
        String[] rest = Arrays.copyOfRange(a, Math.min(1, a.length), a.length);
        switch (what) {
            case "" -> plugin.browser().open(p);
            case "help", "?" -> help(p);
            case "sell" -> sell(p, rest);
            case "search", "find" -> search(p, String.join(" ", rest).trim());
            case "player" -> {
                if (rest.length != 1) {
                    no(p, "usage", "usage", "/" + label + " player " + plugin.messages().raw(PATH + "nick", "<nick>"));
                } else {
                    plugin.browser().player(p, rest[0]);
                }
            }
            case "sound", "sounds" -> {
                boolean quiet = !plugin.silent(p.getUniqueId());
                plugin.silent(p.getUniqueId(), quiet);
                say(p, quiet ? "sound-silent" : "sound-loud");
                plugin.sound(p, "click"); // silent once he has switched them off
            }
            case "hist", "history" -> history(p);
            default -> no(p, "unknown", "label", label);
        }
        return true;
    }

    private void help(Player p) {
        plugin.messages().sendList(p, PATH + "help");
        plugin.sound(p, "click");
    }

    // ---------------------------------------------------------------- selling

    private void sell(Player p, String[] a) {
        Sell s = SellArgs.parse(a);
        switch (s.kind()) {
            case MARKET, FULL -> plugin.market().sell(p, s.price(), s.kind() == SellArgs.Kind.FULL);
            case AUTO -> {
                if (plugin.limits().mayAuto(p)) {
                    plugin.market().sellAuto(p);
                } else {
                    no(p, "auto-premium");
                }
            }
            case BIDS -> plugin.bids().sell(p, s.price(), s.step(), s.seconds());
            default -> {
                if (s.why().equals("usage")) {
                    plugin.messages().sendList(p, PATH + "sell-usage");
                    plugin.sound(p, "refused");
                } else {
                    no(p, "bad-" + s.why(), "word", a[s.bad()]);
                }
            }
        }
    }

    // ---------------------------------------------------------------- finding

    private void search(Player p, String words) {
        if (!words.isEmpty()) {
            plugin.browser().search(p, words);
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.isEmpty()) {
            no(p, "search-usage");
        } else {
            plugin.browser().like(p, hand);
        }
    }

    private void history(Player p) {
        int most = Math.max(1, Math.min(100, plugin.getConfig().getInt("history-lines", 15)));
        plugin.desk().history(p.getUniqueId(), most, news -> {
            if (!p.isOnline()) {
                return;
            }
            if (news.isEmpty()) {
                say(p, "hist-empty");
                return;
            }
            plugin.messages().sendList(p, PATH + "hist-head", "n", String.valueOf(news.size()));
            news.forEach(n -> plugin.announcer().line(p, PATH + "hist-line", n));
            plugin.sound(p, "click");
        });
    }

    // ---------------------------------------------------------------- admins

    private void admin(CommandSender s, String label, String[] a) {
        if (!s.hasPermission("auctionfy.admin")) {
            no(s, "no-permission");
            return;
        }
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        switch (what) {
            case "reload" -> say(s, plugin.reloadAll() ? "reloaded" : "reload-errors");
            case "remove" -> {
                long id = a.length > 2 && a[2].matches("#?\\d{1,18}") ? Long.parseLong(a[2].replace("#", "")) : -1;
                if (id < 0) {
                    no(s, "usage", "usage", "/" + label + " admin remove <id>");
                    return;
                }
                plugin.desk().remove(id, lot -> say(s, lot == null ? "removed-none" : "removed", "id", String.valueOf(id),
                        "player", lot == null ? "" : lot.sellerName()));
            }
            default -> plugin.messages().sendList(s, PATH + "admin-help");
        }
    }

    // ---------------------------------------------------------------- TAB

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        if (a.length <= 1) {
            List<String> all = new ArrayList<>(WORDS);
            if (s.hasPermission("auctionfy.admin")) {
                all.add("admin");
            }
            return Words.starting(all, a.length == 0 ? "" : a[0]);
        }
        String what = a[0].toLowerCase(Locale.ROOT);
        String last = a[a.length - 1];
        switch (what) {
            case "sell" -> {
                return Words.starting(sellHints(s, a.length - 1), last);
            }
            case "search", "find" -> {
                return Words.complete(plugin.browser().onSale(), Arrays.copyOfRange(a, 1, a.length));
            }
            case "player" -> {
                return a.length == 2 ? Words.starting(plugin.browser().sellers(), last) : List.of();
            }
            case "admin" -> {
                if (!s.hasPermission("auctionfy.admin")) {
                    return List.of();
                }
                if (a.length == 2) {
                    return Words.starting(ADMIN, last);
                }
                if (a.length == 3 && a[1].equalsIgnoreCase("remove")) {
                    return Words.starting(plugin.desk().lots().stream().map(Lot::id).sorted().limit(100).map(String::valueOf).toList(), last);
                }
                return List.of();
            }
            default -> {
                return List.of();
            }
        }
    }

    /** What the n-th word after sell can be. */
    private List<String> sellHints(CommandSender s, int n) {
        boolean longer = s instanceof Player p && plugin.limits().longer(p);
        return switch (n) {
            case 1 -> {
                List<String> out = new ArrayList<>(List.of("1000", "10k", "100k", "1m"));
                if (s instanceof Player p && plugin.limits().mayAuto(p)) {
                    out.add(0, "auto");
                }
                yield out;
            }
            case 2 -> List.of("full", "100", "1k", "10k");
            case 3 -> longer ? List.of("1h", "6h", "12h", "24h") : List.of("1h", "6h", "12h");
            default -> List.of();
        };
    }
}
