package me.tearsmilk.skillsfy.command;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Tops;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.perk.FeatureModule;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** /skills, for players. */
public final class UserCommands {

    private static final String USE = "skillsfy.use";
    private static final String CONFIRM = "confirm";

    private final SkillsFyPlugin plugin;
    private final FeatureModule features;
    private final Commands root;

    public UserCommands(SkillsFyPlugin plugin, FeatureModule features) {
        this.plugin = plugin;
        this.features = features;
        this.root = new Commands(plugin);
    }

    public void register() {
        add("open", USE, (p, a) -> plugin.gui().openMain(p), null);
        add("info", USE, this::info, features::skillIds);
        root.add(new Sub("top", USE) {
            @Override
            public void run(CommandSender sender, String[] args) {
                top(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return args.length == 1 ? features.skillIds() : Collections.emptyList();
            }
        });
        add("perk", USE, this::perk, () -> {
            List<String> ids = new ArrayList<>();
            features.perks(null).forEach(x -> ids.add(x.id()));
            return ids;
        });
        add("reset", "skillsfy.reset", this::reset, () -> {
            List<String> all = features.skillIds();
            all.add("all");
            return all;
        });
        add("shop", "skillsfy.shop", (p, a) -> {
            if (a.length == 0) {
                plugin.gui().openShop(p);
            } else {
                features.buy(p, a[0], ok -> { });
            }
        }, features.shop()::ids);
        add("claim", USE, (p, a) -> {
            if (a.length > 0 && a[0].equalsIgnoreCase("all")) {
                features.claim(p, null);
            } else {
                plugin.gui().openClaims(p);
            }
        }, () -> Collections.singletonList("all"));
        add("settings", USE, (p, a) -> plugin.gui().openSettings(p), null);
        root.add(new Sub("help", USE) {
            @Override
            public void run(CommandSender sender, String[] args) {
                root.help(sender);
            }
        });
        root.register();
    }

    private void add(String name, String permission, BiConsumer<Player, String[]> action, Supplier<List<String>> words) {
        root.add(new Sub(name, permission) {
            @Override
            public void run(CommandSender sender, String[] args) {
                if (sender instanceof Player) {
                    action.accept((Player) sender, args);
                } else {
                    plugin.messages().send(sender, "command.players-only");
                }
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return words == null || args.length != 1 ? Collections.emptyList() : words.get();
            }
        });
    }

    /** null after telling that there is no such skill */
    private Skill skill(CommandSender to, String id) {
        Skill s = plugin.engine().skill(id);
        if (s == null) {
            plugin.messages().send(to, "command.no-skill", "skill", id);
        }
        return s;
    }

    private void info(Player p, String[] args) {
        if (args.length == 0) {
            plugin.gui().openMain(p);
            return;
        }
        Skill s = skill(p, args[0]);
        if (s != null) {
            plugin.gui().openSkill(p, s.id);
        }
    }

    private void top(CommandSender sender, String[] args) {
        Skill s = args.length == 0 ? null : skill(sender, args[0]);
        if (args.length > 0 && s == null) {
            return;
        }
        String id = s == null ? null : s.id;
        if (sender instanceof Player) {
            plugin.gui().openTop((Player) sender, id);
            return;
        }
        List<Tops.Row> rows = plugin.data().tops().top(id, 0, 10);
        plugin.messages().send(sender, rows.isEmpty() ? "top.empty" : "top.title", "skill", features.boosterModule().skill(s == null ? "*" : s.id));
        for (int i = 0; i < rows.size(); i++) {
            sender.sendMessage(plugin.messages().line(sender, "top.line", "place", String.valueOf(i + 1), "player", rows.get(i).name, "level", String.valueOf(rows.get(i).level),
                    "xp", plugin.messages().number(rows.get(i).xp)));
        }
    }

    /** Says what a perk does and what is missing, with "take" takes it. */
    private void perk(Player p, String[] args) {
        Features.Perk perk = args.length == 0 ? null : features.perk(args[0].toLowerCase(Locale.ROOT));
        if (perk == null) {
            plugin.messages().send(p, args.length == 0 ? "help.skills.perk" : "command.no-perk", "perk", args.length == 0 ? "" : args[0]);
            return;
        }
        Data d = plugin.data().get(p).view();
        List<Features.Reason> why = features.why(p, d, perk);
        if (args.length > 1 && args[1].equalsIgnoreCase("take")) {
            why = features.take(p, perk.id());
            if (why.isEmpty()) {
                plugin.messages().send(p, "perk.taken", "perk", perk.name(), "level", String.valueOf(plugin.data().get(p).view().perk(perk.id())),
                        "points", String.valueOf(plugin.data().get(p).view().points));
                return;
            }
        }
        int level = d.perk(perk.id());
        plugin.messages().send(p, "perk.info", "perk", perk.name(), "level", String.valueOf(level), "max", String.valueOf(perk.maxLevel()));
        for (String line : perk.lore(Math.max(1, level))) {
            p.sendMessage(Messages.format(p, "&7" + line));
        }
        if (perk.active()) {
            p.sendMessage(plugin.messages().line(p, "perk.how", "gesture", perk.gesture(), "cooldown", String.valueOf(Math.round(perk.cooldown(Math.max(1, level)))),
                    "energy", String.valueOf(Math.round(perk.energy(Math.max(1, level))))));
        }
        for (Features.Reason r : why) {
            p.sendMessage(plugin.messages().line(p, "perk.why." + r.why.name().toLowerCase(Locale.ROOT), "have", String.valueOf(r.have), "need", String.valueOf(r.need),
                    "skill", features.boosterModule().skill(perk.skill()), "perk", r.id == null ? "" : features.perk(r.id).name()));
        }
        if (why.isEmpty()) {
            p.sendMessage(plugin.messages().line(p, "perk.can", "id", perk.id(), "cost", String.valueOf(perk.cost(level + 1))));
        }
    }

    /** Asks once more, the menu does that itself. */
    private void reset(Player p, String[] args) {
        String id = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        Skill s = id.equals("all") || id.isEmpty() ? null : skill(p, id);
        if (id.isEmpty()) {
            p.sendMessage(plugin.messages().line(p, "help.skills.reset"));
        } else if (id.equals("all") || s != null) {
            String of = s == null ? null : s.id;
            if (Arrays.asList(args).contains(CONFIRM)) {
                features.reset(p, of, false, ok -> { });
                return;
            }
            String price = features.resetPrice(p, of);
            plugin.messages().send(p, "reset.ask", "skill", features.boosterModule().skill(of == null ? "*" : of), "price", price.isEmpty() ? plugin.messages().line(p, "shop.free") : price,
                    "command", "/skills reset " + id + " " + CONFIRM);
        }
    }
}
