package me.tearsmilk.skillsfy.command;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.economy.Economy;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.gui.MenuExporter;
import me.tearsmilk.skillsfy.item.SavedItems;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Span;
import me.tearsmilk.skillsfy.perk.FeatureModule;
import me.tearsmilk.skillsfy.shop.Money;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** /skillsfy, all for admins. */
public final class AdminCommands {

    private static final String ADMIN = "skillsfy.admin";

    private interface Action {
        void run(CommandSender sender, String[] args);
    }

    /** Words for the argument number n (from 0). */
    private interface Words {
        List<String> of(String[] args, int n);
    }

    private final SkillsFyPlugin plugin;
    private final FeatureModule features;
    private final Commands root;

    public AdminCommands(SkillsFyPlugin plugin, FeatureModule features) {
        this.plugin = plugin;
        this.features = features;
        this.root = new Commands(plugin, "skillsfy");
    }

    public void register() {
        add("edit", this::edit, (a, n) -> n == 0 ? names(a[0]) : list());
        add("info", (s, a) -> player(s, a, "info", 0, 1, p -> info(s, p)), (a, n) -> n == 0 ? names(a[0]) : list());
        add("xp", this::xp, (a, n) -> n == 0 ? list("give", "take", "set") : n == 1 ? names(a[1]) : n == 2 ? features.skillIds() : n == 3 ? list("100", "1000") : list());
        add("level", this::level, (a, n) -> n == 0 ? list("set") : n == 1 ? names(a[1]) : n == 2 ? features.skillIds() : n == 3 ? list("1", "10", "50") : list());
        add("points", this::points, (a, n) -> n == 0 ? list("give", "take", "set") : n == 1 ? names(a[1]) : n == 2 ? list("1", "5") : list());
        add("perk", this::perk, (a, n) -> n == 0 ? list("set") : n == 1 ? names(a[1]) : n == 2 ? perkIds() : n == 3 ? list("0", "1", "5") : list());
        add("reset", (s, a) -> player(s, a, "reset", 0, 1, p -> {
            String skill = a.length > 1 && !a[1].equalsIgnoreCase("all") ? a[1].toLowerCase(Locale.ROOT) : null;
            if (skill != null && plugin.engine().skill(skill) == null) {
                messages().send(s, "command.no-skill", "skill", skill);
            } else {
                features.adminReset(s, p, skill);
            }
        }), (a, n) -> n == 0 ? names(a[0]) : n == 1 ? plus(features.skillIds(), "all") : list());
        add("booster", this::booster, (a, n) -> {
            boolean global = a[0].equalsIgnoreCase("global");
            boolean stop = a[0].equalsIgnoreCase("stop");
            int k = global ? n + 1 : n;
            return n == 0 ? list("give", "global", "stop") : k == 1 ? stop ? plus(names(a[1]), "global") : names(a[1]) : k == 2 ? plus(features.skillIds(), "*")
                    : stop ? list() : k == 3 ? list("1.5", "2") : k == 4 ? list("30m", "1h", "1d") : list();
        });
        add("item", this::item, (a, n) -> n == 0 ? list("give", "save", "delete", "list") : a[0].equalsIgnoreCase("delete") && n == 1 ? features.savedItems().names()
                : !a[0].equalsIgnoreCase("give") ? list() : n == 1 ? online() : n == 2 ? itemLines() : n == 3 ? list("1", "10") : list());
        add("eco", this::eco, (a, n) -> n == 0 ? list("balance", "give", "take", "set") : n == 1 ? names(a[1])
                : n == 2 && !a[0].equals("balance") ? list("100", "1000") : list());
        add("export", this::export, (a, n) -> n == 0 ? new ArrayList<>(MenuExporter.TARGETS) : list());
        add("reload", (s, a) -> {
            List<String> problems = plugin.reloadAll();
            messages().send(s, problems.isEmpty() ? "admin.reload.done" : "admin.reload.problems", "count", String.valueOf(problems.size()));
            for (String p : problems.subList(0, Math.min(10, problems.size()))) {
                s.sendMessage("- " + p);
            }
        }, null);
        add("help", (s, a) -> root.help(s), null);
        root.register();
    }

    private Messages messages() {
        return plugin.messages();
    }

    private void add(String name, Action action, Words words) {
        root.add(new Sub(name, ADMIN) {
            @Override
            public void run(CommandSender sender, String[] args) {
                action.run(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return words == null ? new ArrayList<>() : words.of(args, args.length - 1);
            }
        });
    }

    private static List<String> list(String... words) {
        return new ArrayList<>(Arrays.asList(words));
    }

    private static List<String> plus(List<String> list, String word) {
        list.add(word);
        return list;
    }

    private static List<String> online() {
        List<String> out = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out;
    }

    /** Players online and everybody with data. */
    private List<String> names(String begin) {
        Set<String> out = new LinkedHashSet<>(online());
        out.addAll(plugin.data().tops().names(begin, 50));
        return new ArrayList<>(out);
    }

    private List<String> perkIds() {
        List<String> out = new ArrayList<>();
        features.perks(null).forEach(p -> out.add(p.id()));
        return out;
    }

    private List<String> itemLines() {
        List<String> out = new ArrayList<>();
        features.savedItems().names().forEach(n -> out.add("saved:" + n));
        String skill = features.skillIds().isEmpty() ? "mining" : features.skillIds().get(0);
        out.addAll(list("scroll:" + skill + ":500", "booster:" + skill + ":2:1h", "global-booster:*:1.5:30m", "points:1"));
        return out;
    }

    private void how(CommandSender sender, String name) {
        sender.sendMessage(messages().line(sender, "help.skillsfy." + name));
    }

    /** null after telling that there is no such player */
    private UUID find(CommandSender sender, String name) {
        UUID id = plugin.data().find(name);
        if (id == null) {
            messages().send(sender, "command.no-player", "player", name);
        }
        return id;
    }

    /** Argument number "at" is a player; goes on with his data, online or not. */
    private void player(CommandSender sender, String[] args, String name, int at, int needed, Consumer<Profile> then) {
        if (args.length < needed) {
            how(sender, name);
            return;
        }
        UUID id = find(sender, args[at]);
        if (id != null) {
            plugin.data().with(id, sender, then);
        }
    }

    /** -1 after telling that this is no number */
    private double number(CommandSender sender, String text) {
        double v;
        try {
            v = Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            v = -1;
        }
        if (!(v >= 0) || v > 1e12) {
            messages().send(sender, "admin.number");
            return -1;
        }
        return v;
    }

    // ---------------------------------------------------------------- players

    private void edit(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            messages().send(sender, "command.players-only");
            return;
        }
        UUID id = args.length == 0 ? ((Player) sender).getUniqueId() : find(sender, args[0]);
        if (id != null) {
            plugin.gui().openEditor((Player) sender, id);
        }
    }

    private void info(CommandSender sender, Profile p) {
        Data d = p.view();
        String name = plugin.data().name(p.id);
        if (p.isBroken()) {
            messages().send(sender, "admin.broken", "player", name);
            return;
        }
        int place = plugin.data().tops().place(p.id, null);
        messages().send(sender, "admin.info.title", "player", name, "power", String.valueOf(plugin.engine().power(d)), "place", place == 0 ? "-" : String.valueOf(place),
                "points", String.valueOf(d.points), "claims", String.valueOf(d.claims.size()));
        for (Skill s : plugin.engine().skills()) {
            if (d.xp(s.id) > 0) {
                sender.sendMessage(messages().line(null, "admin.info.skill", "skill", s.name, "level", String.valueOf(s.level(d.xp(s.id))), "xp", messages().number(d.xp(s.id))));
            }
        }
        for (Booster b : me.tearsmilk.skillsfy.booster.Boosters.active(d)) {
            sender.sendMessage(messages().line(null, "admin.info.booster", "skill", features.boosterModule().skill(b.skill), "multiplier", Scale.text(b.multiplier),
                    "time", messages().time((b.until - System.currentTimeMillis()) / 1000)));
        }
    }

    private void xp(CommandSender sender, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        player(sender, Arrays.asList("give", "take", "set").contains(what) ? args : new String[0], "xp", 1, 4, p -> {
            double v = number(sender, args[3]);
            if (v >= 0) {
                features.adminXp(sender, p, args[2], what.equals("take") ? -v : v, what.equals("set"));
            }
        });
    }

    private void level(CommandSender sender, String[] args) {
        player(sender, args.length > 0 && args[0].equalsIgnoreCase("set") ? args : new String[0], "level", 1, 4, p -> {
            double v = number(sender, args[3]);
            if (v >= 0) {
                features.adminLevel(sender, p, args[2], (int) Math.min(100000, v));
            }
        });
    }

    private void points(CommandSender sender, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        player(sender, Arrays.asList("give", "take", "set").contains(what) ? args : new String[0], "points", 1, 3, p -> {
            int v = (int) Math.min(1_000_000, number(sender, args[2]));
            if (v >= 0) {
                features.adminPoints(sender, p, what.equals("take") ? -v : v, what.equals("set"));
            }
        });
    }

    private void perk(CommandSender sender, String[] args) {
        player(sender, args.length > 0 && args[0].equalsIgnoreCase("set") ? args : new String[0], "perk", 1, 4, p -> {
            double v = number(sender, args[3]);
            if (v >= 0) {
                features.adminPerk(sender, p, args[2].toLowerCase(Locale.ROOT), (int) Math.min(1000, v));
            }
        });
    }

    // ---------------------------------------------------------------- boosters

    /** give PLAYER SKILL MULTIPLIER TIME | global SKILL MULTIPLIER TIME | stop PLAYER|global [SKILL] */
    private void booster(CommandSender sender, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (what.equals("stop") && args.length > 1) {
            String skill = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : null;
            Consumer<Profile> stop = p -> messages().send(sender, "admin.booster.stopped", "count", String.valueOf(features.boosterModule().stop(p, skill)));
            if (args[1].equalsIgnoreCase("global")) {
                stop.accept(null);
            } else {
                player(sender, args, "booster", 1, 2, stop);
            }
            return;
        }
        boolean global = what.equals("global");
        int at = global ? 1 : 2;
        if (!global && !what.equals("give") || args.length < at + 3) {
            how(sender, "booster");
            return;
        }
        String skill = args[at].toLowerCase(Locale.ROOT);
        if (!skill.equals("*") && plugin.engine().skill(skill) == null) {
            messages().send(sender, "command.no-skill", "skill", skill);
            return;
        }
        double multiplier = number(sender, args[at + 1]);
        if (multiplier < 0) {
            return;
        }
        long seconds;
        try {
            seconds = Span.parse(args[at + 2]);
        } catch (IllegalArgumentException e) {
            messages().send(sender, "admin.time");
            return;
        }
        if (multiplier <= 1 || multiplier > 1000) {
            messages().send(sender, "admin.booster.multiplier");
            return;
        }
        Consumer<Profile> then = p -> {
            if (p != null && p.isBroken()) {
                messages().send(sender, "admin.broken", "player", plugin.data().name(p.id));
                return;
            }
            features.boost(p, skill, multiplier, seconds, sender instanceof Player ? sender.getName() : messages().plain("booster.server"));
            messages().send(sender, "admin.booster.given", "player", p == null ? messages().plain("booster.everybody") : plugin.data().name(p.id),
                    "skill", features.boosterModule().skill(skill), "multiplier", Scale.text(multiplier), "time", messages().time(seconds));
        };
        if (global) {
            then.accept(null);
        } else {
            player(sender, args, "booster", 1, 5, then);
        }
    }

    // ---------------------------------------------------------------- items

    private void item(CommandSender sender, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        SavedItems saved = features.savedItems();
        if (what.equals("list")) {
            messages().send(sender, saved.names().isEmpty() ? "admin.item.none" : "admin.item.list", "names", String.join(", ", saved.names()));
        } else if ((what.equals("save") || what.equals("delete")) && args.length > 1) {
            String name = args[1].toLowerCase(Locale.ROOT);
            if (what.equals("delete")) {
                messages().send(sender, saved.put(name, null) ? "admin.item.deleted" : "admin.item.unknown", "name", name);
            } else if (!(sender instanceof Player)) {
                messages().send(sender, "command.players-only");
            } else if (!name.matches("[a-zа-яё0-9_-]{1,40}")) {
                messages().send(sender, "admin.item.name");
            } else {
                ItemStack hand = ((Player) sender).getInventory().getItemInMainHand();
                messages().send(sender, hand.getType().isAir() ? "admin.item.empty-hand" : saved.put(name, hand.clone()) ? "admin.item.saved" : "admin.item.failed", "name", name);
            }
        } else if (what.equals("give") && args.length > 2) {
            give(sender, args);
        } else {
            how(sender, "item");
        }
    }

    /** give PLAYER ITEM [NUMBER] */
    private void give(CommandSender sender, String[] args) {
        Player p = Bukkit.getPlayerExact(args[1]);
        String number = args.length > 3 ? args[3] : "1";
        if (p == null) {
            messages().send(sender, "command.no-player", "player", args[1]);
            return;
        }
        if (!number.matches("[1-9]\\d{0,3}")) {
            messages().send(sender, "admin.number");
            return;
        }
        String line = args[2] + " " + number;
        ItemStack item;
        try {
            features.savedItems().check(line, features.skillItems());
            item = features.savedItems().make(new SavedItems.Line(line), features.skillItems());
        } catch (IllegalArgumentException e) {
            messages().send(sender, "admin.item.wrong", "why", e.getMessage());
            return;
        }
        if (item == null) {
            messages().send(sender, "admin.item.unknown", "name", args[2]);
            return;
        }
        plugin.sched().with(p, () -> {
            for (int left = item.getAmount(); left > 0; left -= item.getMaxStackSize()) {
                ItemStack part = item.clone();
                part.setAmount(Math.min(left, item.getMaxStackSize()));
                p.getInventory().addItem(part).values().forEach(i -> p.getWorld().dropItem(p.getLocation(), i));
            }
            messages().send(sender, "admin.item.given", "player", p.getName(), "name", args[2], "count", number);
        });
    }

    // ---------------------------------------------------------------- the rest

    private void eco(CommandSender sender, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length < (what.equals("balance") ? 2 : 3) || !Arrays.asList("balance", "give", "take", "set").contains(what)) {
            how(sender, "eco");
            return;
        }
        UUID id = find(sender, args[1]);
        double sum = id == null ? -1 : what.equals("balance") ? 0 : number(sender, args[2]);
        if (sum < 0) {
            return;
        }
        OfflinePlayer p = Bukkit.getOfflinePlayer(id);
        Economy e = plugin.economy().builtIn();
        boolean ok = what.equals("balance") || (what.equals("give") ? e.deposit(p, sum) : what.equals("take") ? e.withdraw(p, sum)
                : plugin.economy().builtIn().set(p, sum));
        plugin.economy().builtIn().save();
        messages().send(sender, ok ? "admin.eco.balance" : "admin.eco.failed", "player", plugin.data().name(id), "money", Money.text(plugin, e, e.balance(p)));
        Economy used = plugin.economy().resolve(null);
        if (used != e) {
            messages().send(sender, "admin.eco.other", "economy", used == null ? "-" : used.id());
        }
    }

    private void export(CommandSender sender, String[] args) {
        String target = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!MenuExporter.TARGETS.contains(target)) {
            how(sender, "export");
            return;
        }
        try {
            new MenuExporter(plugin).export(target).forEach(f -> messages().send(sender, "admin.export.done", "file", f.getPath()));
        } catch (IOException e) {
            plugin.trouble("Export", e);
            messages().send(sender, "admin.export.failed");
        }
    }
}
