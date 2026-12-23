package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Spot;
import me.tearsmilk.bossfy.command.Sub;
import me.tearsmilk.bossfy.economy.BuiltInEconomy;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/** menu, top, rewards, buy, core, altar, npc, item, eco, export. */
final class ServiceCommands {

    private final BossFyPlugin plugin;
    private final ServiceModule service;

    private ServiceCommands(BossFyPlugin plugin, ServiceModule service) {
        this.plugin = plugin;
        this.service = service;
    }

    static void register(BossFyPlugin plugin, ServiceModule service) {
        ServiceCommands c = new ServiceCommands(plugin, service);
        c.add("menu", "bossfy.use", c::menu, a -> a.length == 1 ? Arrays.asList("shop", "bosses") : null);
        c.add("top", "bossfy.use", c::top, a -> a.length == 1 ? Arrays.asList("kills", "wins", "damage") : null);
        c.add("rewards", "bossfy.use", c::rewards, a -> a.length == 1 ? Collections.singletonList("take") : null);
        c.add("buy", "bossfy.buy", c::buy, (s, a) -> a.length == 1 ? c.cores(true) : a.length == 2 && s.hasPermission("bossfy.admin") ? c.players() : null);
        c.add("core", "bossfy.admin", c::core, a -> a.length == 1 ? Collections.singletonList("give") : a.length == 2 ? c.players() : a.length == 3 ? c.cores(false) : null);
        c.add("altar", "bossfy.admin", c::altar, a -> a.length == 1 ? Arrays.asList("set", "remove", "list") : a.length == 2 && a[0].equals("set") ? c.arenas() : null);
        c.add("npc", "bossfy.admin", c::npc, c::npcWords);
        c.add("item", "bossfy.admin", c::item, a -> a.length == 1 ? Arrays.asList("save", "get", "remove", "list") : a.length == 2 ? service.saved().names() : null);
        c.add("eco", "bossfy.admin", c::eco, a -> a.length == 1 ? Arrays.asList("give", "take", "set", "balance") : a.length == 2 ? c.players() : null);
        c.add("export", "bossfy.admin", c::export, a -> a.length == 1 ? MenuExporter.TARGETS : null);
    }

    private void add(String name, String permission, BiConsumer<CommandSender, String[]> code, Function<String[], Collection<String>> words) {
        add(name, permission, code, (sender, args) -> words.apply(args));
    }

    private void add(String name, String permission, BiConsumer<CommandSender, String[]> code, BiFunction<CommandSender, String[], Collection<String>> words) {
        plugin.commands().add(new Sub(name, permission) {
            @Override
            public void run(CommandSender sender, String[] args) {
                code.accept(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                Collection<String> all = words.apply(sender, args);
                return all == null ? Collections.emptyList() : new ArrayList<>(all);
            }
        });
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    /** Without a prefix, may have several lines. */
    private void help(CommandSender to, String name) {
        for (String l : plugin.messages().raw("help." + name, name).split("\n")) {
            to.sendMessage(Messages.format(null, l));
        }
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player) {
            return (Player) sender;
        }
        say(sender, "command.players-only");
        return null;
    }

    private List<String> players() {
        List<String> out = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out;
    }

    private List<String> cores(boolean sold) {
        List<String> out = new ArrayList<>();
        service.cores().all().forEach(c -> {
            if (c.sold || !sold) {
                out.add(c.id);
            }
        });
        return out;
    }

    private List<String> arenas() {
        List<String> out = new ArrayList<>();
        plugin.arenas().all().forEach(a -> out.add(a.id));
        return out;
    }

    /** Online, or somebody who has fought here. Unknown names are not looked up on the net. */
    private OfflinePlayer find(CommandSender sender, String name) {
        Player p = Bukkit.getPlayerExact(name);
        UUID known = p == null ? service.stats().find(name) : null;
        if (p == null && known == null) {
            say(sender, "command.no-player", "player", name);
            return null;
        }
        return p != null ? p : Bukkit.getOfflinePlayer(known);
    }

    // ---------------------------------------------------------------- for players

    private void menu(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p != null) {
            String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            if (word.equals("shop")) {
                service.menus().shop(p);
            } else if (word.equals("bosses")) {
                service.menus().themes(p);
            } else {
                service.menus().main(p);
            }
        }
    }

    private void top(CommandSender sender, String[] args) {
        Stats.Order order = Stats.Order.KILLS;
        for (Stats.Order o : Stats.Order.values()) {
            order = args.length > 0 && o.name().equalsIgnoreCase(args[0]) ? o : order;
        }
        if (sender instanceof Player) {
            service.menus().top((Player) sender, order);
            return;
        }
        int n = 0;
        for (Stats.Row r : service.stats().top(order)) {
            if (++n <= 10) {
                sender.sendMessage(plugin.messages().get("top.line", "place", String.valueOf(n), "player", r.name, "kills", String.valueOf(r.kills),
                        "wins", String.valueOf(r.wins), "damage", plugin.messages().number(r.damage)));
            }
        }
        if (n == 0) {
            say(sender, "top.nobody");
        }
    }

    private void rewards(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) {
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("take")) {
            List<Claim> all = service.claims().of(p.getUniqueId());
            if (all.isEmpty()) {
                say(p, "rewards.nothing");
            } else {
                service.menus().take(p, all);
            }
        } else {
            service.menus().rewards(p, 0);
        }
    }

    /** buy CORE for oneself; buy CORE PLAYER from the console or by an admin: the named player pays. */
    private void buy(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                service.menus().shop((Player) sender);
            } else {
                help(sender, "buy");
            }
            return;
        }
        Player p;
        if (args.length > 1 && sender.hasPermission("bossfy.admin")) {
            p = Bukkit.getPlayerExact(args[1]);
            if (p == null) {
                say(sender, "command.no-player", "player", args[1]);
                return;
            }
        } else {
            p = player(sender);
        }
        if (p != null) {
            Cores.Core c = service.cores().get(args[0]);
            plugin.sched().with(p, () -> service.shop().buy(p, c, null));
        }
    }

    // ---------------------------------------------------------------- for admins

    private void core(CommandSender sender, String[] args) {
        if (args.length < 3 || !args[0].equalsIgnoreCase("give")) {
            help(sender, "core");
            return;
        }
        Cores.Core c = service.cores().get(args[2]);
        if (c == null) {
            say(sender, "core.no-such", "id", args[2]);
            return;
        }
        int n = 1;
        try {
            n = args.length > 3 ? Math.max(1, Math.min(2304, Integer.parseInt(args[3]))) : 1;
        } catch (NumberFormatException e) {
            help(sender, "core");
            return;
        }
        OfflinePlayer to = find(sender, args[1]);
        if (to == null) {
            return;
        }
        List<Claim> all = new ArrayList<>();
        ItemStack one = service.cores().item(c, 1);
        for (int left = n; left > 0; left -= one.getMaxStackSize()) {
            all.add(Claim.item(Claims.newId(), to.getUniqueId(), service.cores().item(c, Math.min(left, one.getMaxStackSize())), service.cores().name(c)));
        }
        String name = service.cores().name(c);
        String count = String.valueOf(n);
        String who = String.valueOf(to.getName());
        service.claims().add(all, () -> {
            say(sender, "core.gave", "core", name, "count", count, "player", who);
            Player p = plugin.isEnabled() ? Bukkit.getPlayer(to.getUniqueId()) : null;
            if (p != null) {
                plugin.sched().entity(p, () -> {
                    say(p, "core.got", "core", name, "count", count);
                    if (service.claims().collect(p, all) > 0) {
                        service.rewards().stored(p);
                    }
                });
            }
        });
    }

    /** An arena id, or null for any; "" when it does not exist (reported). */
    private String arena(CommandSender sender, String[] args, int at) {
        if (args.length <= at || args[at].equalsIgnoreCase("any")) {
            return null;
        }
        String id = args[at].toLowerCase(Locale.ROOT);
        if (plugin.arenas().get(id) == null) {
            say(sender, "command.no-arena", "id", id);
            return "";
        }
        return id;
    }

    private void altar(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (service.places().broken()) {
            say(sender, "altar.broken");
            return;
        }
        if (word.equals("list")) {
            list(sender, Places.Kind.ALTAR);
            return;
        }
        if (!word.equals("set") && !word.equals("remove")) {
            help(sender, "altar");
            return;
        }
        Player p = player(sender);
        if (p == null) {
            return;
        }
        Block b = p.getTargetBlockExact(6);
        if (b == null || b.getType() == Material.AIR) {
            say(p, "altar.look");
        } else if (word.equals("remove")) {
            say(p, service.places().remove(Places.Kind.ALTAR, Places.altarId(b)) ? "altar.removed" : "altar.not-one");
        } else {
            String arena = arena(p, args, 1);
            if (!"".equals(arena)) {
                service.places().put(new Places.Place(Places.Kind.ALTAR, Places.altarId(b), b.getWorld().getName(),
                        new Spot(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, 0, 0), arena, null, null));
                say(p, "altar.set", "arena", arena == null ? plugin.messages().plain("altar.any-arena") : arena);
            }
        }
    }

    private void list(CommandSender to, Places.Kind... kinds) {
        int n = 0;
        for (Places.Kind k : kinds) {
            for (Places.Place p : service.places().all(k)) {
                n++;
                to.sendMessage(plugin.messages().get("altar.line", "kind", k.name().toLowerCase(Locale.ROOT), "id", p.id,
                        "world", p.world == null ? "-" : p.world, "arena", p.arena == null ? plugin.messages().plain("altar.any-arena") : p.arena));
            }
        }
        if (n == 0) {
            say(to, "altar.none");
        }
    }

    private List<String> npcWords(String[] a) {
        if (a.length == 1) {
            return Arrays.asList("create", "move", "name", "remove", "link", "unlink", "list");
        }
        List<String> out = new ArrayList<>();
        if (a.length == 2 && Arrays.asList("move", "name", "remove").contains(a[0])) {
            service.places().all(Places.Kind.NPC).forEach(p -> out.add(p.id));
        } else if (a.length == 2 && a[0].equals("unlink")) {
            service.places().all(Places.Kind.CITIZENS).forEach(p -> out.add(p.id));
        } else if (a.length == 3 && a[0].equals("create")) {
            for (EntityType t : EntityType.values()) {
                if (t.isSpawnable() && t.getEntityClass() != null && LivingEntity.class.isAssignableFrom(t.getEntityClass())) {
                    out.add(t.name());
                }
            }
        } else if (a.length == 4 && a[0].equals("create") || a.length == 3 && a[0].equals("link")) {
            return arenas();
        }
        return out;
    }

    private void npc(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        Places places = service.places();
        if (places.broken()) {
            say(sender, "altar.broken");
            return;
        }
        if (word.equals("list")) {
            list(sender, Places.Kind.NPC, Places.Kind.CITIZENS);
            return;
        }
        if (args.length < 2 || !npcWords(new String[] {""}).contains(word)) {
            help(sender, "npc");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        Places.Place old = places.get(Places.Kind.NPC, id);
        switch (word) {
            case "link": {
                String arena = arena(sender, args, 2);
                if (!id.matches("\\d{1,9}")) {
                    help(sender, "npc");
                } else if (!Bukkit.getPluginManager().isPluginEnabled("Citizens")) {
                    say(sender, "npc.no-citizens");
                } else if (!"".equals(arena)) {
                    places.put(new Places.Place(Places.Kind.CITIZENS, id, null, null, arena, null, null));
                    say(sender, "npc.linked", "id", id);
                }
                return;
            }
            case "unlink":
                say(sender, places.remove(Places.Kind.CITIZENS, id) ? "npc.removed" : "npc.no-such", "id", id);
                return;
            case "remove":
                say(sender, places.remove(Places.Kind.NPC, id) ? "npc.removed" : "npc.no-such", "id", id);
                return;
            case "create": {
                Player p = player(sender);
                String arena = p == null ? "" : arena(p, args, 3);
                EntityType type = args.length > 2 ? Compat.entity(args[2]) : EntityType.VILLAGER;
                if ("".equals(arena)) {
                    return;
                }
                if (!id.matches("[a-z0-9_-]{1,32}")) {
                    say(p, "arena.bad-id");
                } else if (old != null) {
                    say(p, "npc.exists", "id", id);
                } else if (type == null || type.getEntityClass() == null || !type.isSpawnable() || type == EntityType.ARMOR_STAND || type == EntityType.ENDER_DRAGON
                        || !LivingEntity.class.isAssignableFrom(type.getEntityClass())) {
                    say(p, "npc.bad-entity", "entity", args[2]);
                } else {
                    places.put(new Places.Place(Places.Kind.NPC, id, p.getWorld().getName(), Places.stand(p), arena, type.name(), null));
                    say(p, "npc.created", "id", id);
                }
                return;
            }
            default:
        }
        if (old == null) {
            say(sender, "npc.no-such", "id", id);
        } else if (word.equals("move")) {
            Player p = player(sender);
            if (p != null) {
                places.put(new Places.Place(Places.Kind.NPC, id, p.getWorld().getName(), Places.stand(p), old.arena, old.entity, old.name));
                say(p, "npc.changed", "id", id);
            }
        } else {
            String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            places.put(new Places.Place(Places.Kind.NPC, id, old.world, old.spot, old.arena, old.entity, name.isEmpty() ? null : name));
            say(sender, "npc.changed", "id", id);
        }
    }

    private void item(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String name = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (word.equals("list")) {
            say(sender, "item.list", "names", String.join(", ", service.saved().names()));
            return;
        }
        if (!Arrays.asList("save", "get", "remove").contains(word) || !name.matches("[a-z0-9_-]{1,32}")) {
            help(sender, "item");
            return;
        }
        if (word.equals("remove")) {
            service.saved().set(name, null);
            say(sender, "item.removed", "name", name);
            return;
        }
        Player p = player(sender);
        if (p == null) {
            return;
        }
        if (word.equals("get")) {
            ItemStack i = service.saved().get(name);
            if (i == null) {
                say(p, "item.no-such", "name", name);
            } else {
                Items.give(p, i);
            }
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType() == Material.AIR) {
            say(p, "item.empty-hand");
        } else {
            service.saved().set(name, hand.clone());
            say(p, "item.saved", "name", name);
        }
    }

    private void eco(CommandSender sender, String[] args) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length < 2 || !Arrays.asList("give", "take", "set", "balance").contains(word) || args.length < 3 && !word.equals("balance")) {
            help(sender, "eco");
            return;
        }
        OfflinePlayer to = find(sender, args[1]);
        if (to == null) {
            return;
        }
        boolean ok = true;
        if (!word.equals("balance")) {
            double sum;
            try {
                sum = Double.parseDouble(args[2]);
            } catch (NumberFormatException e) {
                sum = -1;
            }
            if (!(sum >= 0) || sum > 1e12) {
                say(sender, "eco.bad-sum");
                return;
            }
            ok = word.equals("give") ? eco.deposit(to, sum) : word.equals("take") ? eco.withdraw(to, sum) : eco.set(to, sum);
            plugin.io(eco::save);
        }
        say(sender, ok ? "eco.balance" : "eco.not-enough", "player", String.valueOf(to.getName()), "balance", service.shop().money(eco, eco.balance(to)));
        if (plugin.economy().resolve("default") != eco) {
            say(sender, "eco.not-used");
        }
    }

    private void export(CommandSender sender, String[] args) {
        String target = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!MenuExporter.TARGETS.contains(target)) {
            help(sender, "export");
            return;
        }
        try {
            for (File f : service.exporter().export(target)) {
                say(sender, "export.done", "file", plugin.getDataFolder().getParentFile().toPath().relativize(f.toPath()).toString());
            }
            say(sender, "export.next-" + target);
            if (!plugin.getConfig().getBoolean("cores.shop")) {
                say(sender, "export.shop-off");
            }
        } catch (IOException e) {
            plugin.trouble("Export", e);
            say(sender, "export.failed");
        }
    }
}
