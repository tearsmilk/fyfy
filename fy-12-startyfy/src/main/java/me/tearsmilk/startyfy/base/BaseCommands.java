package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.economy.BuiltInEconomy;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Ground;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/** The small ones: modes, flight, health, inventories, weather, money. */
final class BaseCommands {

    private final StartyFyPlugin plugin;
    private final BaseModule base;

    BaseCommands(StartyFyPlugin plugin, BaseModule base) {
        this.plugin = plugin;
        this.base = base;
    }

    void add(BiFunction<String, String[], Cmd> make) {
        make.apply("gm", new String[0]).min(1).run((s, a) -> {
            GameMode m = mode(a[0]);
            if (m == null) {
                throw new Commands.Usage();
            }
            mode(s, a, 1, m);
        }).complete((s, a) -> a.length == 1 ? Arrays.asList("survival", "creative", "adventure", "spectator") : others(s, "startyfy.gm.others", a.length == 2));
        String[][] modes = {{"gms", "SURVIVAL"}, {"gmc", "CREATIVE"}, {"gma", "ADVENTURE"}, {"gmsp", "SPECTATOR"}};
        for (String[] m : modes) {
            make.apply(m[0], new String[0]).perm("startyfy.gm").run((s, a) -> mode(s, a, 0, GameMode.valueOf(m[1]))).complete((s, a) -> others(s, "startyfy.gm.others", a.length == 1));
        }
        self(make, "fly", p -> {
            boolean on = !p.getPersistentDataContainer().has(base.flyKey(), PersistentDataType.BYTE);
            if (on) {
                p.getPersistentDataContainer().set(base.flyKey(), PersistentDataType.BYTE, (byte) 1);
                p.setAllowFlight(true);
            } else {
                p.getPersistentDataContainer().remove(base.flyKey());
                if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                    p.setFlying(false);
                    p.setAllowFlight(false);
                    p.setFallDistance(0);
                }
            }
            return on ? "do.fly-on" : "do.fly-off";
        });
        self(make, "god", p -> {
            if (!base.gods.remove(p.getUniqueId())) {
                base.gods.add(p.getUniqueId());
                return "do.god-on";
            }
            return "do.god-off";
        });
        self(make, "heal", p -> {
            if (p.isDead()) {
                return "do.dead";
            }
            p.setHealth(Compat.attribute(p, "MAX_HEALTH"));
            p.setFoodLevel(20);
            p.setSaturation(10);
            p.setFireTicks(0);
            p.setRemainingAir(p.getMaximumAir());
            for (PotionEffect e : p.getActivePotionEffects()) {
                p.removePotionEffect(e.getType());
            }
            return "do.heal";
        });
        self(make, "feed", p -> {
            p.setFoodLevel(20);
            p.setSaturation(10);
            return "do.feed";
        }, "eat");
        self(make, "clearinv", p -> {
            p.getInventory().clear();
            return "do.clear";
        }, "ci");
        make.apply("speed", new String[0]).min(1).run(this::speed).complete((s, a) -> a.length == 1 ? Arrays.asList("walk", "fly", "1", "2", "5") : Arrays.asList("1", "2", "5", "10"));
        make.apply("repair", new String[] {"fix"}).player(this::repair).complete((s, a) -> a.length == 1 ? Arrays.asList("hand", "all") : Collections.emptyList());
        make.apply("hat", new String[0]).everyone().player((p, a) -> hat(p));
        make.apply("invsee", new String[0]).min(1).player((p, a) -> see(p, a[0], false)).complete(BaseModule::people);
        make.apply("ecsee", new String[0]).perm("startyfy.invsee").min(1).player((p, a) -> see(p, a[0], true)).complete(BaseModule::people);
        make.apply("craft", new String[] {"wb"}).player((p, a) -> p.openWorkbench(null, true));
        make.apply("highest", new String[0]).player((p, a) -> highest(p));
        make.apply("near", new String[0]).player((p, a) -> near(p));
        make.apply("broadcast", new String[] {"bc"}).min(1).run((s, a) -> {
            String line = Messages.format(null, plugin.messages().raw("do.broadcast", "{text}"), "text", String.join(" ", a));
            Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(line));
            Bukkit.getConsoleSender().sendMessage(line);
        });
        sky(make, "day", w -> w.setTime(1000));
        sky(make, "night", w -> w.setTime(14000));
        sky(make, "sun", w -> {
            w.setStorm(false);
            w.setThundering(false);
            w.setWeatherDuration(20 * 60 * 15);
        });
        sky(make, "rain", w -> {
            w.setStorm(true);
            w.setThundering(false);
            w.setWeatherDuration(20 * 60 * 10);
        });
        sky(make, "storm", w -> {
            w.setStorm(true);
            w.setThundering(true);
            w.setWeatherDuration(20 * 60 * 10);
            w.setThunderDuration(20 * 60 * 10);
        });
        make.apply("tphere", new String[] {"s"}).min(1).player((p, a) -> {
            Player o = base.online(p, a[0]);
            if (o != null && o != p) {
                Location to = p.getLocation();
                plugin.sched().with(o, () -> base.travels().move(o, to, null, () -> { }));
                plugin.messages().send(p, "do.tphere", "player", o.getName());
            }
        }).complete(BaseModule::people);
        make.apply("tpto", new String[] {"goto"}).min(1).player((p, a) -> {
            Player o = base.online(p, a[0]);
            if (o != null && o != p) {
                plugin.sched().with(o, () -> {
                    Location to = o.getLocation();
                    plugin.sched().with(p, () -> base.travels().move(p, to, () -> plugin.messages().send(p, "tpa.here", "player", o.getName()), () -> { }));
                });
            }
        }).complete(BaseModule::people);
        make.apply("balance", new String[] {"bal", "money"}).everyone().run(this::balance).complete((s, a) -> others(s, "startyfy.balance.others", a.length == 1));
        make.apply("pay", new String[0]).everyone().min(2).player(this::pay).complete(BaseModule::people);
        make.apply("eco", new String[0]).min(3).run(this::eco)
                .complete((s, a) -> a.length == 1 ? Arrays.asList("give", "take", "set") : a.length == 2 ? null : Collections.emptyList());
    }

    private static Collection<String> others(CommandSender s, String permission, boolean here) {
        return here && s.hasPermission(permission) ? null : Collections.emptyList();
    }

    /** Whom the command is for: the one named in args[at], who needs PERMISSION.others, or the sender himself; null = told already. */
    private Player who(CommandSender s, String[] args, int at, String permission) {
        if (args.length > at) {
            if (!s.hasPermission(permission + ".others")) {
                plugin.messages().send(s, "command.no-permission", "permission", permission + ".others");
                return null;
            }
            return base.online(s, args[at]);
        }
        if (!(s instanceof Player)) {
            throw new Commands.Usage();
        }
        return (Player) s;
    }

    private void self(BiFunction<String, String[], Cmd> make, String name, Function<Player, String> what, String... aliases) {
        make.apply(name, aliases).run((s, a) -> {
            Player p = who(s, a, 0, "startyfy." + name);
            if (p != null) {
                plugin.sched().with(p, () -> tell(s, p, what.apply(p)));
            }
        }).complete((s, a) -> others(s, "startyfy." + name + ".others", a.length == 1));
    }

    private void tell(CommandSender s, Player p, String text) {
        plugin.messages().send(p, text);
        if (s != p) {
            plugin.messages().send(s, "do.for", "player", p.getName(), "what", plugin.messages().raw(text, text));
        }
    }

    private static GameMode mode(String text) {
        switch (text.toLowerCase(Locale.ROOT)) {
            case "0": case "s": case "survival":
                return GameMode.SURVIVAL;
            case "1": case "c": case "creative":
                return GameMode.CREATIVE;
            case "2": case "a": case "adventure":
                return GameMode.ADVENTURE;
            case "3": case "sp": case "spectator":
                return GameMode.SPECTATOR;
            default:
                return null;
        }
    }

    private void mode(CommandSender s, String[] args, int at, GameMode mode) {
        Player p = who(s, args, at, "startyfy.gm");
        String permission = "startyfy.gm." + mode.name().toLowerCase(Locale.ROOT);
        if (p == null) {
            return;
        }
        if (s.isPermissionSet(permission) && !s.hasPermission(permission)) { // a mode can be taken away from a helper
            plugin.messages().send(s, "command.no-permission", "permission", permission);
            return;
        }
        plugin.sched().with(p, () -> {
            p.setGameMode(mode);
            tell(s, p, "do.mode-" + mode.name().toLowerCase(Locale.ROOT));
        });
    }

    private void speed(CommandSender s, String[] a) {
        boolean named = a[0].equalsIgnoreCase("walk") || a[0].equalsIgnoreCase("fly");
        int at = named ? 1 : 0;
        if (a.length <= at) {
            throw new Commands.Usage();
        }
        double n;
        try {
            n = Double.parseDouble(a[at].replace(',', '.'));
        } catch (NumberFormatException e) {
            n = -1;
        }
        if (!(n > 0 && n <= 10)) {
            plugin.messages().send(s, "do.speed-range");
            return;
        }
        double speed = n;
        Player p = who(s, a, at + 1, "startyfy.speed");
        if (p != null) {
            plugin.sched().with(p, () -> {
                boolean fly = named ? a[0].equalsIgnoreCase("fly") : p.isFlying();
                float normal = fly ? 0.1f : 0.2f;
                // 1 is the usual speed, 10 the biggest one the game allows
                float v = (float) (speed <= 1 ? normal * speed : normal + (speed - 1) / 9 * (1 - normal));
                if (fly) {
                    p.setFlySpeed(v);
                } else {
                    p.setWalkSpeed(v);
                }
                tell(s, p, fly ? "do.speed-fly" : "do.speed-walk");
            });
        }
    }

    private void repair(Player p, String[] a) {
        List<ItemStack> items = new ArrayList<>();
        if (a.length > 0 && a[0].equalsIgnoreCase("all")) {
            if (!p.hasPermission("startyfy.repair.all")) {
                plugin.messages().send(p, "command.no-permission", "permission", "startyfy.repair.all");
                return;
            }
            items.addAll(Arrays.asList(p.getInventory().getContents()));
        } else {
            items.add(p.getInventory().getItemInMainHand());
        }
        int done = 0;
        for (ItemStack i : items) {
            if (i != null && i.getType().getMaxDurability() > 0 && i.getItemMeta() instanceof Damageable && ((Damageable) i.getItemMeta()).hasDamage()) {
                org.bukkit.inventory.meta.ItemMeta meta = i.getItemMeta();
                ((Damageable) meta).setDamage(0);
                i.setItemMeta(meta);
                done++;
            }
        }
        plugin.messages().send(p, done > 0 ? "do.repaired" : "do.nothing-broken", "count", String.valueOf(done));
    }

    private void hat(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        ItemStack head = p.getInventory().getHelmet();
        if (hand.getType() == Material.AIR) {
            plugin.messages().send(p, "do.hat-empty");
            return;
        }
        if (head != null && head.getEnchantmentLevel(Enchantment.BINDING_CURSE) > 0 && p.getGameMode() != GameMode.CREATIVE) {
            plugin.messages().send(p, "do.hat-cursed");
            return;
        }
        if (hand.getAmount() > 1 && head != null && head.getType() != Material.AIR && p.getInventory().firstEmpty() < 0) {
            plugin.messages().send(p, "kit.no-room", "slots", "1");
            return;
        }
        ItemStack one = hand.clone();
        one.setAmount(1);
        if (hand.getAmount() > 1) {
            hand.setAmount(hand.getAmount() - 1);
            p.getInventory().setItemInMainHand(hand);
            p.getInventory().setHelmet(one);
            if (head != null && head.getType() != Material.AIR) {
                p.getInventory().addItem(head);
            }
        } else {
            p.getInventory().setHelmet(one);
            p.getInventory().setItemInMainHand(head);
        }
        plugin.messages().send(p, "do.hat");
    }

    private void see(Player p, String name, boolean chest) {
        Player o = base.online(p, name);
        if (o == null) {
            return;
        }
        if (o != p && o.hasPermission("startyfy.invsee.hidden") && !p.hasPermission("startyfy.invsee.all")) {
            plugin.messages().send(p, "do.see-forbidden", "player", o.getName());
            return;
        }
        if (o == p && !chest) {
            plugin.messages().send(p, "tpa.self");
            return;
        }
        if (!plugin.sched().owns(o)) { // another region works on another thread, his things must not be touched from here
            plugin.messages().send(p, "do.see-far", "player", o.getName());
            return;
        }
        Inventory inv = chest ? o.getEnderChest() : o.getInventory();
        p.openInventory(inv);
    }

    private void highest(Player p) {
        Location at = p.getLocation();
        World w = at.getWorld();
        int from = w.getEnvironment() == World.Environment.NETHER ? 126 : w.getHighestBlockYAt(at) + 1;
        for (int y = from; y > Ground.min(w) + 1; y--) {
            Location l = new Location(w, at.getBlockX() + 0.5, y, at.getBlockZ() + 0.5, at.getYaw(), at.getPitch());
            if (Ground.stands(l) && !l.clone().subtract(0, 1, 0).getBlock().isPassable()) {
                base.travels().move(p, l, () -> plugin.messages().send(p, "do.highest"), () -> { });
                return;
            }
        }
        plugin.messages().send(p, "travel.not-safe");
    }

    private void near(Player p) {
        List<String> out = new ArrayList<>();
        Location me = p.getLocation();
        for (Player o : Bukkit.getOnlinePlayers()) {
            Location l = o.getLocation();
            if (o != p && p.canSee(o) && o.getGameMode() != GameMode.SPECTATOR && l.getWorld() == me.getWorld() && l.distance(me) <= base.near) {
                out.add(o.getName() + " (" + Math.round(l.distance(me)) + ")");
            }
        }
        plugin.messages().send(p, out.isEmpty() ? "do.near-nobody" : "do.near", "list", String.join(", ", out), "blocks", String.valueOf(Math.round(base.near)));
    }

    private void sky(BiFunction<String, String[], Cmd> make, String name, Consumer<World> change) {
        boolean time = name.equals("day") || name.equals("night");
        make.apply(name, new String[0]).perm(time ? "startyfy.time" : "startyfy.weather").run((s, a) -> {
            World w = a.length > 0 ? Bukkit.getWorld(a[0]) : s instanceof Player ? ((Player) s).getWorld() : Bukkit.getWorlds().get(0);
            if (w == null) {
                plugin.messages().send(s, "travel.no-world");
                return;
            }
            plugin.sched().global(() -> change.accept(w));
            plugin.messages().send(s, "do." + name, "world", w.getName());
        }).complete((s, a) -> {
            List<String> worlds = new ArrayList<>();
            Bukkit.getWorlds().forEach(w -> worlds.add(w.getName()));
            return worlds;
        });
    }

    // ---------------------------------------------------------------- money

    private void balance(CommandSender s, String[] a) {
        if (base.money().economy() == null) {
            plugin.messages().send(s, "money.off");
        } else if (a.length > 0 && s.hasPermission("startyfy.balance.others")) {
            OfflinePlayer o = base.known(a[0]);
            plugin.messages().send(s, o == null ? "base.never-seen" : "money.his", "player", Messages.literal(plugin.names().name(o, a[0])),
                    "sum", o == null ? "" : base.money().show(base.money().balance(o)));
        } else if (s instanceof Player) {
            plugin.messages().send(s, "money.yours", "sum", base.money().show(base.money().balance((Player) s)));
        } else {
            throw new Commands.Usage();
        }
    }

    private void pay(Player p, String[] a) {
        Player o = base.online(p, a[0]);
        double sum = Money.parse(a[1]);
        Economy e = base.money().economy();
        if (o == null) {
            return;
        }
        if (o == p) {
            plugin.messages().send(p, "money.self");
        } else if (sum < base.payMin || e == null || e.whole() && sum != Math.rint(sum)) {
            plugin.messages().send(p, e == null ? "money.off" : "money.bad-sum", "min", base.money().show(base.payMin));
        } else if (e instanceof BuiltInEconomy) { // both sides in one step
            if (((BuiltInEconomy) e).transfer(p.getUniqueId(), o.getUniqueId(), sum)) {
                plugin.messages().send(p, "money.paid", "player", o.getName(), "sum", base.money().show(sum));
                plugin.messages().send(o, "money.got", "player", p.getName(), "sum", base.money().show(sum));
            } else {
                plugin.messages().send(p, e.balance(p) < sum ? "money.not-enough" : "money.failed", "sum", base.money().show(Math.max(0, sum - e.balance(p))));
            }
        } else if (!e.withdraw(p, sum)) {
            plugin.messages().send(p, "money.not-enough", "sum", base.money().show(Math.max(0, sum - e.balance(p))));
        } else if (!e.deposit(o, sum)) {
            base.money().giveBack(p, sum);
            plugin.messages().send(p, "money.failed");
        } else {
            plugin.messages().send(p, "money.paid", "player", o.getName(), "sum", base.money().show(sum));
            plugin.messages().send(o, "money.got", "player", p.getName(), "sum", base.money().show(sum));
        }
    }

    private void eco(CommandSender s, String[] a) {
        OfflinePlayer o = base.known(a[1]);
        double sum = a[2].equals("0") ? 0 : Money.parse(a[2]);
        Economy e = base.money().economy();
        if (o == null) {
            plugin.messages().send(s, "base.never-seen", "player", Messages.literal(a[1]));
            return;
        }
        if (sum < 0 || e == null) {
            plugin.messages().send(s, e == null ? "money.off" : "command.number", "text", Messages.literal(a[2]));
            return;
        }
        BuiltInEconomy own = plugin.economy().builtIn();
        double had = e.balance(o);
        boolean ok;
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "give":
                ok = e.deposit(o, sum);
                break;
            case "take":
                ok = e.withdraw(o, Math.min(sum, had));
                break;
            case "set":
                ok = e == own ? own.set(o, sum) : sum >= had ? e.deposit(o, sum - had) : e.withdraw(o, had - sum);
                break;
            default:
                throw new Commands.Usage();
        }
        plugin.messages().send(s, ok ? "money.his" : "money.failed", "player", Messages.literal(plugin.names().name(o, a[1])), "sum", base.money().show(e.balance(o)));
    }
}
