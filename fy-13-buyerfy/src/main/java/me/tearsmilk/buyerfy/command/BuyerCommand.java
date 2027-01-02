package me.tearsmilk.buyerfy.command;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.core.Sale;
import me.tearsmilk.buyerfy.core.SaleLog;
import me.tearsmilk.buyerfy.economy.BuiltInEconomy;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.sell.Catalog;
import me.tearsmilk.buyerfy.sell.Seller;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** /buyerfy and its aliases. */
public final class BuyerCommand implements CommandExecutor, TabCompleter {

    private static final List<String> PLAYER = Arrays.asList("season", "sell", "top", "balance", "time", "help");
    private static final List<String> ADMIN = Arrays.asList("admin", "reload", "rotate", "open", "set", "limit", "remove", "additem", "booster", "history", "hot",
            "limits", "info", "npc", "block", "eco", "export");

    private final BuyerFyPlugin plugin;

    public BuyerCommand(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String path, String... values) {
        plugin.messages().send(to, path, values);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        Player p = sender instanceof Player ? (Player) sender : null;
        if (sub.equals("offers") && plugin.offers() != null) { // the special offers check rights and answer themselves
            plugin.offers().command(sender, a);
            return true;
        }
        if (sub.equals("stages") && plugin.stages() != null) {
            plugin.stages().command(sender, a);
            return true;
        }
        if (sub.equals("black") && plugin.black() != null) {
            plugin.black().command(sender, a);
            return true;
        }
        if (sub.equals("multipliers") && plugin.multipliers() != null) {
            plugin.multipliers().command(sender, a);
            return true;
        }
        if (!sub.isEmpty() && !PLAYER.contains(sub) && !ADMIN.contains(sub)) {
            say(sender, "general.unknown");
            return true;
        }
        boolean admin = ADMIN.contains(sub) || sub.equals("season") && a.length > 1;
        if (!sender.hasPermission(admin ? "buyerfy.admin" : sub.equals("sell") ? "buyerfy.sell" : "buyerfy.use")) {
            say(sender, "general.no-permission");
            return true;
        }
        if (p == null && Arrays.asList("", "sell", "admin", "additem", "npc", "block").contains(sub) && !(sub.equals("npc") && a.length > 1 && a[1].equalsIgnoreCase("list"))
                || p == null && sub.equals("season") && a.length == 1) {
            if (sub.isEmpty()) {
                plugin.messages().sendList(sender, "help.admin");
            } else {
                say(sender, "general.only-players");
            }
            return true;
        }
        run(sender, p, sub, a);
        return true;
    }

    private void run(CommandSender sender, Player p, String sub, String[] a) {
        long now = Clock.now();
        Market market = plugin.market();
        switch (sub) {
            case "":
                plugin.menus().open(p);
                return;
            case "help":
                plugin.messages().sendList(sender, "help.player");
                if (sender.hasPermission("buyerfy.admin")) {
                    plugin.messages().sendList(sender, "help.admin");
                }
                return;
            case "season":
                season(sender, p, a, now);
                return;
            case "sell":
                sell(p, a);
                return;
            case "top":
                top(sender);
                return;
            case "balance": {
                Economy e = plugin.economy().resolve("");
                if (p == null || e == null || Double.isNaN(e.balance(p))) {
                    say(sender, p == null ? "general.only-players" : "sell.no-economy");
                } else {
                    say(sender, "general.balance", "sum", plugin.money(e, e.balance(p)), "earned", plugin.money(e, market.earned(p.getUniqueId(), e.id())));
                }
                return;
            }
            case "time":
                say(sender, "general.time", "time", market.rotationTime(now) == 0 ? "-" : plugin.time(market.rotationTime(now)), "season", plugin.time(market.seasonTime(now)));
                return;
            case "admin":
                plugin.adminMenu().open(p);
                return;
            case "reload":
                plugin.reloadAll();
                say(sender, "admin.reloaded");
                return;
            case "rotate":
                market.rotate(now);
                say(sender, "admin.rotated");
                return;
            case "hot":
                say(sender, market.hot(a.length > 1 ? key(a[1], false) : null, now) ? "admin.hot" : "admin.unknown-item", "key", a.length > 1 ? a[1] : "", "item",
                        plugin.name(market.goods(market.hot(), false), false));
                return;
            case "open": {
                Player to = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (to == null) {
                    say(sender, "general.no-player");
                    return;
                }
                String category = a.length > 2 ? a[2] : "";
                plugin.sched().entity(to, () -> {
                    if (category.equalsIgnoreCase("season")) {
                        plugin.menus().season(to);
                    } else {
                        plugin.menus().open(to, category, "");
                    }
                });
                return;
            }
            case "set":
                set(sender, a);
                return;
            case "limit": {
                String key = a.length == 3 ? key(a[1], false) : null;
                if (key == null || !a[2].matches("\\d{1,9}")) {
                    say(sender, key == null && a.length == 3 ? "admin.unknown-item" : "admin.usage-limit", "key", a.length > 1 ? a[1] : "");
                } else {
                    saved(sender, plugin.edits().goods(false, key, "limit", Integer.parseInt(a[2])), "admin.limit", "key", key, "limit", a[2]);
                }
                return;
            }
            case "remove": {
                boolean season = a.length > 1 && a[1].toLowerCase(Locale.ROOT).startsWith("season:");
                String key = a.length < 2 ? null : key(season ? a[1].substring(7) : a[1], season);
                if (key == null) {
                    say(sender, "admin.unknown-item", "key", a.length > 1 ? a[1] : "");
                } else {
                    saved(sender, plugin.edits().set(season ? "season.yml" : "items.yml", null, "items", key), "admin.removed", "key", key);
                }
                return;
            }
            case "additem":
                addItem(p, a);
                return;
            case "booster":
                booster(sender, a, now);
                return;
            case "history":
                history(sender, a);
                return;
            case "limits": {
                UUID id = a.length == 3 && a[1].equalsIgnoreCase("reset") ? find(a[2]) : null;
                if (id == null) {
                    say(sender, a.length == 3 ? "general.no-player" : "admin.usage-limits");
                } else {
                    market.resetLimits(id);
                    say(sender, "admin.limits-reset", "player", a[2]);
                }
                return;
            }
            case "info":
                info(sender, p, a, now);
                return;
            case "npc":
                npc(sender, p, a);
                return;
            case "block":
                block(p, a);
                return;
            case "eco":
                eco(sender, a);
                return;
            case "export":
                export(sender, a);
                return;
            default:
        }
    }

    private void saved(CommandSender sender, boolean ok, String path, String... values) {
        say(sender, ok ? path : "admin.not-saved", values);
    }

    /** The name as it stands in the file, whatever case was typed; null when there is none. */
    private String key(String typed, boolean season) {
        List<Goods> all = season ? plugin.catalog().season : plugin.catalog().goods;
        for (Goods g : all == null ? Collections.<Goods>emptyList() : all) {
            if (g.key.equalsIgnoreCase(typed)) {
                return g.key;
            }
        }
        return null;
    }

    /** A price or a multiplier: positive and finite. NaN when it is not. */
    private static double number(String text) {
        return text.matches("\\d{1,9}([.,]\\d{1,6})?") ? Double.parseDouble(text.replace(',', '.')) : Double.NaN;
    }

    private UUID find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        UUID known = plugin.market().find(name);
        if (known != null) {
            return known;
        }
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            if (name.equalsIgnoreCase(o.getName())) {
                return o.getUniqueId();
            }
        }
        return null;
    }

    private void sell(Player p, String[] a) {
        if (plugin.trade() != null) { // into the goods of trade: hand, all or a good, with one, stack, all or a number
            String w = a.length > 1 ? a[1] : "";
            String n = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "all";
            int amount = n.equals("all") ? Integer.MAX_VALUE : n.equals("one") ? 1 : n.equals("stack") ? 64 : n.matches("\\d{1,9}") ? Integer.parseInt(n) : 0;
            if (w.isEmpty() || amount < 1) {
                say(p, "sell.usage");
            } else {
                plugin.trade().sellCommand(p, w, amount);
            }
            return;
        }
        String what = a.length > 1 ? a[1] : "";
        int amount = Integer.MAX_VALUE;
        Goods g = null;
        boolean season = what.toLowerCase(Locale.ROOT).startsWith("season:");
        if (!what.isEmpty() && !what.equalsIgnoreCase("all") && !what.equalsIgnoreCase("hand")) {
            String typed = season ? what.substring(7) : what;
            for (String key : plugin.market().prices(season).keySet()) {
                g = key.equalsIgnoreCase(typed) ? plugin.market().goods(key, season) : g;
            }
            if (g == null) {
                say(p, key(typed, season) == null ? "sell.unknown" : "sell.not-bought", "key", what);
                return;
            }
        }
        if (a.length > 2) {
            String n = a[2].toLowerCase(Locale.ROOT);
            int stack = g != null ? g.stack : Math.max(1, p.getInventory().getItemInMainHand().getMaxStackSize());
            amount = n.equals("all") ? amount : n.equals("one") ? 1 : n.equals("stack") ? stack : n.matches("\\d{1,9}") ? Integer.parseInt(n) : 0;
        }
        if (what.isEmpty() || amount < 1 || what.equalsIgnoreCase("all") && a.length > 2) {
            say(p, "sell.usage");
        } else if (what.equalsIgnoreCase("all")) {
            plugin.seller().sell(p, Seller.Ask.everything(false));
        } else if (what.equalsIgnoreCase("hand")) {
            plugin.seller().sell(p, Seller.Ask.slot(p.getInventory().getHeldItemSlot(), amount));
        } else {
            plugin.seller().sell(p, Seller.Ask.one(g.key, season, null, amount));
        }
    }

    private void top(CommandSender sender) {
        Economy e = plugin.economy().resolve("");
        List<Map.Entry<String, Double>> top = e == null ? new ArrayList<>() : plugin.market().top(e.id(), 10);
        say(sender, top.isEmpty() ? "top.empty" : "top.title");
        for (int i = 0; i < top.size(); i++) {
            sender.sendMessage(plugin.messages().get("top.line", "place", String.valueOf(i + 1), "player", top.get(i).getKey(), "sum", plugin.money(e, top.get(i).getValue())));
        }
    }

    private void season(CommandSender sender, Player p, String[] a, long now) {
        if (a.length == 1) {
            plugin.menus().season(p);
        } else if (a[1].equalsIgnoreCase("rotate")) {
            say(sender, plugin.market().rotateSeason(now) ? "admin.season-rotated" : "season.off");
        } else if (a[1].equalsIgnoreCase("set") && a.length == 4) {
            String key = key(a[2], true);
            double price = number(a[3]);
            if (key == null || !(price > 0)) {
                say(sender, key == null ? "admin.unknown-item" : "admin.bad-price", "key", a[2]);
                return;
            }
            // the price the players see; in the file stands the usual one, from which the next weeks are worked out
            Goods g = plugin.catalog().season.stream().filter(x -> x.key.equals(key)).findFirst().get();
            double factor = g.factor > 0 ? g.factor : plugin.catalog().rules.seasonFactor;
            double usual = Math.max(0.01, Math.round(price / factor * 100) / 100D);
            boolean ok = plugin.edits().goods(true, key, "price", usual);
            plugin.market().seasonPrice(key, price);
            plugin.save();
            saved(sender, ok, "admin.season-price", "key", key, "price", plugin.money(g, price));
        } else {
            say(sender, "admin.usage-season");
        }
    }

    private void set(CommandSender sender, String[] a) {
        String key = a.length > 2 ? key(a[1], false) : null;
        String text = a.length == 4 ? a[2] + "-" + a[3] : a.length == 3 ? a[2] : "";
        double[] price = Catalog.price(text);
        if (a.length < 3) {
            say(sender, "admin.usage-set");
        } else if (key == null) {
            Material m = Material.matchMaterial(a[1]);
            if (m == null || !m.isItem() || m.isAir() || price == null) {
                say(sender, m == null ? "admin.unknown-item" : "admin.bad-price", "key", a[1]);
                return;
            }
            Map<String, Object> entry = new HashMap<>();
            entry.put("price", words(price));
            saved(sender, plugin.edits().set("items.yml", entry, "items", m.name()), "admin.added", "key", m.name(), "price", words(price));
        } else if (price == null) {
            say(sender, "admin.bad-price");
        } else {
            saved(sender, plugin.edits().goods(false, key, "price", words(price)), "admin.price", "key", key, "price", words(price));
        }
    }

    private static String words(double[] price) {
        String low = BuyerFyPlugin.number(price[0]).replace(" ", "");
        String high = BuyerFyPlugin.number(price[1]).replace(" ", "");
        return low.equals(high) ? low : low + "-" + high;
    }

    private void addItem(Player p, String[] a) {
        List<String> more = new ArrayList<>(Arrays.asList(a).subList(Math.min(3, a.length), a.length));
        boolean season = more.remove("season");
        String match = more.isEmpty() ? "exact" : more.get(0).toLowerCase(Locale.ROOT);
        double[] price = a.length > 2 ? Catalog.price(a[2]) : null;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (price == null || !a[1].matches("[A-Za-z0-9_-]+") || !Arrays.asList("exact", "name", "material").contains(match)) {
            say(p, "admin.usage-additem");
        } else if (hand.getType() == Material.AIR) {
            say(p, "admin.empty-hand");
        } else if (key(a[1], season) != null) {
            say(p, "admin.exists", "key", a[1]);
        } else {
            // without anything on it the plain rules are the safer ones
            plugin.adminMenu().add(p, a[1], words(price), hand, hand.hasItemMeta() ? match : null, season);
        }
    }

    private void booster(CommandSender sender, String[] a, long now) {
        boolean off = a.length == 3 && a[2].equalsIgnoreCase("off");
        double x = a.length == 4 ? number(a[2]) : 0;
        double minutes = a.length == 4 ? number(a[3]) : 0;
        if (!off && !(x > 0 && x <= 1000 && minutes > 0)) {
            say(sender, "admin.usage-booster");
            return;
        }
        UUID id = a[1].equalsIgnoreCase("all") ? Market.ALL : find(a[1]);
        if (id == null) {
            say(sender, "general.no-player");
            return;
        }
        plugin.market().boost(id, x, minutes, now);
        plugin.save();
        say(sender, off ? "admin.booster-off" : "admin.booster", "player", a[1], "x", BuyerFyPlugin.number(x), "time", plugin.time((long) (minutes * 60000)));
        Player to = Bukkit.getPlayer(id);
        if (to != null && !off && to != sender) {
            say(to, "general.booster", "x", BuyerFyPlugin.number(x), "time", plugin.time((long) (minutes * 60000)));
        }
    }

    // ---------------------------------------------------------------- history

    private void history(CommandSender sender, String[] a) {
        if (a.length < 2) {
            say(sender, "admin.usage-history");
            return;
        }
        String name = a[1];
        int page = a.length > 2 && a[2].matches("[1-9]\\d{0,5}") ? Integer.parseInt(a[2]) : 1;
        UUID id = find(name);
        plugin.io(() -> { // the files may be big
            Set<UUID> ids = new HashSet<>();
            if (id != null) {
                ids.add(id);
            }
            List<File> files = plugin.log().files();
            Collections.reverse(files);
            int size = Math.max(1, plugin.getConfig().getInt("history.page", 10));
            List<Sale> found = new ArrayList<>();
            Map<String, String> ends = new HashMap<>();
            for (File f : files) { // newest day first; the end of a sale from before midnight stands in the day read before
                List<Sale> day = new ArrayList<>();
                try {
                    SaleLog.read(f, 0, line -> {
                        try {
                            if (line[0].equals("S")) {
                                if (line[4].equalsIgnoreCase(name) || ids.contains(UUID.fromString(line[3]))) {
                                    day.add(Sale.read(line));
                                }
                            } else if (line[0].equals("D") || line[0].equals("X")) {
                                ends.put(line[1], line[0]);
                            } else if (line[0].equals("M") && ids.contains(UUID.fromString(line[2]))) {
                                ids.add(UUID.fromString(line[1]));
                            }
                        } catch (RuntimeException e) {
                            // cut off by a crash
                        }
                    });
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not read " + f.getName() + ": " + e);
                }
                Collections.reverse(day);
                day.removeIf(s -> "X".equals(ends.get(s.id)));
                found.addAll(day);
                if (found.size() > page * size) {
                    break; // the older days are of no interest
                }
            }
            int from = (page - 1) * size;
            if (from >= found.size()) {
                say(sender, "history.empty", "player", name);
                return;
            }
            say(sender, "history.title", "player", name, "page", String.valueOf(page));
            DateTimeFormatter time = DateTimeFormatter.ofPattern(plugin.messages().raw("history.time", "dd.MM HH:mm")).withZone(ZoneId.systemDefault());
            for (Sale s : found.subList(from, Math.min(found.size(), from + size))) {
                String goods = s.parts.stream().map(x -> (x.season ? plugin.messages().raw("history.season-mark", "*") : "") + name(x) + " {#soft}\u00d7" + x.amount).collect(Collectors.joining("{#soft}, "));
                me.tearsmilk.buyerfy.util.Translate.send(sender, plugin.messages().get("history.line", "time", time.format(Instant.ofEpochMilli(s.time)), "goods", goods, "amount", String.valueOf(s.amount()),
                        "sum", plugin.money(plugin.economy().resolve(s.economy), s.sum), "x", BuyerFyPlugin.number(s.multiplier),
                        "state", "D".equals(ends.get(s.id)) ? "" : plugin.messages().raw("history.open", "?")));
            }
            if (found.size() > from + size) {
                sender.sendMessage(plugin.messages().get("history.more", "player", name, "page", String.valueOf(page + 1)));
            }
        });
    }

    private String name(Sale.Part x) {
        for (Goods g : x.season ? plugin.catalog().season == null ? Collections.<Goods>emptyList() : plugin.catalog().season : plugin.catalog().goods) {
            if (g.key.equals(x.key)) {
                return plugin.name(g, x.season);
            }
        }
        return plugin.messages().raw("items." + x.key, x.key);
    }

    // ---------------------------------------------------------------- the rest

    /** key=value for support, the same in every language. */
    private void info(CommandSender sender, Player p, String[] a, long now) {
        UUID id = a.length > 1 ? find(a[1]) : p == null ? null : p.getUniqueId();
        if (a.length > 1 && id == null) {
            say(sender, "general.no-player");
            return;
        }
        Economy e = plugin.economy().resolve("");
        Player online = id == null ? null : Bukkit.getPlayer(id);
        StringBuilder out = new StringBuilder("BuyerFy ").append(plugin.getDescription().getVersion()).append(" economy=").append(e == null ? "none" : e.id());
        if (id != null) {
            double rank = online == null ? 1 : plugin.seller().rank(online);
            out.append(" player=").append(id).append(" multiplier=").append(plugin.market().multiplier(id, rank, now))
                    .append(" earned=").append(e == null ? 0 : plugin.market().earned(id, e.id())).append(" sold=").append(plugin.market().sold(id, false))
                    .append(" seasonsold=").append(plugin.market().sold(id, true)).append(" balance=").append(e == null ? 0 : e.balance(Bukkit.getOfflinePlayer(id)));
        }
        sender.sendMessage(out.append(' ').append(plugin.market().describe(id == null ? Market.ALL : id, now)).append(" prices={")
                .append(plugin.market().prices(false).entrySet().stream().map(x -> x.getKey() + "=" + x.getValue()).collect(Collectors.joining(","))).append('}').toString());
    }

    private void npc(CommandSender sender, Player p, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (what.equals("create")) {
            plugin.spots().create(p.getLocation());
            say(p, "npc.created");
        } else if (what.equals("remove")) {
            say(p, plugin.spots().removeNear(p.getLocation()) == null ? "npc.none" : "npc.removed");
        } else if (what.equals("list")) {
            List<String> all = plugin.spots().list();
            say(sender, all.isEmpty() ? "npc.empty" : "npc.list");
            all.forEach(sender::sendMessage);
        } else {
            say(sender, "npc.usage");
        }
    }

    private void block(Player p, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        Block at = p.getTargetBlockExact(6);
        if (!what.equals("add") && !what.equals("remove")) {
            say(p, "npc.usage-block");
        } else if (at == null) {
            say(p, "npc.no-block");
        } else if (what.equals("add")) {
            plugin.spots().addBlock(at);
            say(p, "npc.block-added");
        } else {
            say(p, plugin.spots().removeBlock(at) ? "npc.block-removed" : "npc.no-block");
        }
    }

    private void eco(CommandSender sender, String[] a) {
        BuiltInEconomy own = plugin.economy().builtIn();
        String what = a.length > 2 ? a[1].toLowerCase(Locale.ROOT) : "";
        double sum = a.length > 3 ? a[3].equals("0") ? 0 : number(a[3]) : Double.NaN;
        if (!Arrays.asList("give", "take", "set", "get").contains(what) || !what.equals("get") && Double.isNaN(sum)) {
            say(sender, "admin.usage-eco");
            return;
        }
        UUID id = find(a[2]);
        if (id == null) {
            say(sender, "general.no-player");
            return;
        }
        OfflinePlayer to = Bukkit.getOfflinePlayer(id);
        boolean ok = what.equals("get") || (what.equals("give") ? own.deposit(to, sum) : what.equals("take") ? own.withdraw(to, sum) : own.set(to, sum));
        say(sender, ok ? "admin.eco" : "admin.eco-failed", "player", a[2], "sum", plugin.money(own, own.balance(to)));
    }

    private void export(CommandSender sender, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (!what.equals("deluxemenus") && !what.equals("chestcommands")) {
            say(sender, "admin.usage-export");
            return;
        }
        try {
            say(sender, "admin.exported", "file", plugin.exporter().export(what.equals("deluxemenus")).getPath());
        } catch (IOException e) {
            plugin.getLogger().warning("Export failed: " + e);
            say(sender, "admin.not-saved");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission("buyerfy.admin");
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("offers") && a.length > 1 && plugin.offers() != null) {
            return plugin.offers().complete(sender, a);
        }
        if (sub.equals("stages") && a.length > 1 && plugin.stages() != null) {
            return plugin.stages().complete(sender, a);
        }
        if (sub.equals("black") && a.length > 1 && plugin.black() != null) {
            return plugin.black().complete(sender, a);
        }
        if (sub.equals("multipliers") && a.length > 1 && plugin.multipliers() != null) {
            return plugin.multipliers().complete(sender, a);
        }
        if (a.length == 1) {
            if (plugin.offers() != null) {
                out.add("offers");
            }
            if (plugin.stages() != null) {
                out.add("stages");
            }
            if (plugin.black() != null) {
                out.add("black");
            }
            if (plugin.multipliers() != null) {
                out.add("multipliers");
            }
            out.addAll(PLAYER);
            if (admin) {
                out.addAll(ADMIN);
            }
        } else if (sub.equals("sell") && plugin.trade() != null && sender instanceof Player) {
            if (a.length == 2) {
                out.addAll(Arrays.asList("hand", "all"));
                out.addAll(plugin.trade().words((Player) sender));
            } else if (a.length == 3) {
                out.addAll(Arrays.asList("one", "stack", "all"));
            }
        } else if (sub.equals("sell")) {
            if (a.length == 2) {
                out.addAll(Arrays.asList("hand", "all"));
                out.addAll(plugin.market().prices(false).keySet());
                plugin.market().prices(true).keySet().forEach(k -> out.add("season:" + k));
            } else if (a.length == 3) {
                out.addAll(Arrays.asList("one", "stack", "all"));
            }
        } else if (admin) {
            if (a.length == 2) {
                switch (sub) {
                    case "set":
                    case "limit":
                    case "remove":
                    case "hot":
                        plugin.catalog().goods.forEach(g -> out.add(g.key));
                        break;
                    case "season":
                        out.addAll(Arrays.asList("rotate", "set"));
                        break;
                    case "npc":
                        out.addAll(Arrays.asList("create", "remove", "list"));
                        break;
                    case "block":
                        out.addAll(Arrays.asList("add", "remove"));
                        break;
                    case "eco":
                        out.addAll(Arrays.asList("give", "take", "set", "get"));
                        break;
                    case "export":
                        out.addAll(Arrays.asList("deluxemenus", "chestcommands"));
                        break;
                    case "limits":
                        out.add("reset");
                        break;
                    case "booster":
                        out.add("all");
                        return names(out, a);
                    case "open":
                    case "history":
                    case "info":
                        return names(out, a);
                    default:
                }
            } else if (a.length == 3 && sub.equals("season") && plugin.catalog().season != null) {
                plugin.catalog().season.forEach(g -> out.add(g.key));
            } else if (a.length == 3 && sub.equals("open")) {
                out.addAll(plugin.catalog().categories.keySet());
                out.add("season");
            } else if (a.length == 3 && (sub.equals("eco") || sub.equals("limits"))) {
                return names(out, a);
            } else if (a.length > 3 && sub.equals("additem")) {
                out.addAll(Arrays.asList("exact", "name", "material", "season"));
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(typed)).collect(Collectors.toList());
    }

    private static List<String> names(List<String> out, String[] a) {
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(a[a.length - 1].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
    }
}
