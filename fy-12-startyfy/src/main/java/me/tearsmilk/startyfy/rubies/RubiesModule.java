package me.tearsmilk.startyfy.rubies;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.RubiesApi;
import me.tearsmilk.startyfy.api.RubiesChangeEvent;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Numbers;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** A second currency beside the money, for what a server sells. */
public final class RubiesModule extends Module implements RubiesApi {

    private static final String ADMIN = "startyfy.rubies.admin";
    private static final String OTHERS = "startyfy.rubies.others";

    private volatile Purse purse;
    private volatile String name = "";
    private volatile String format = "{sum}";
    private volatile String separator = ",";
    private volatile boolean pay;
    private volatile long payMin;

    public RubiesModule(StartyFyPlugin plugin) {
        super(plugin, "rubies");
    }

    @Override
    protected void reload(Problems problems) {
        name = conf().getString("name");
        separator = conf().getString("number-separator");
        format = conf().getString("format").replace("{symbol}", conf().getString("symbol")).replace("{color}", "{" + conf().getString("color") + "}");
        if (!conf().getString("color").matches("#[0-9a-fA-F]{6}")) {
            problems.add("modules/rubies.yml", "color: #RRGGBB - " + conf().getString("color"));
            format = format.replace("{" + conf().getString("color") + "}", "");
        }
        pay = conf().getBoolean("pay.enabled");
        payMin = Math.max(1, conf().getLong("pay.min"));
    }

    @Override
    protected void enable() {
        try {
            purse = new Purse(new File(plugin.getDataFolder(), "data/rubies.txt"), plugin.getLogger());
        } catch (IOException e) {
            throw new IllegalStateException("data/rubies.txt: " + e.getMessage(), e);
        }
        identity("rubies", (from, to) -> purse.move(from, to));
        every(20L, () -> plugin.io(this::sync));
        plugin.placeholders().add("rubies", (p, rest) -> !rest.isEmpty() ? null : p == null || !on() ? "0" : number(get(p.getUniqueId())));
        plugin.placeholders().add("amethysts", (p, rest) -> !rest.isEmpty() ? null : p == null || !on() ? "0" : number(get(p.getUniqueId()))); // the new name of the same
        command("rubies", "amethysts", "amethyst", "ametist", "ruby").everyone().run(this::command).complete(this::words);
    }

    @Override
    protected void disable() {
        Purse p = purse;
        purse = null;
        if (p != null) {
            try {
                p.close();
            } catch (IOException e) {
                plugin.trouble("data/rubies.txt", e);
            }
        }
    }

    private void sync() {
        Purse p = purse;
        if (p != null) {
            try {
                p.sync();
            } catch (IOException e) {
                plugin.trouble("data/rubies.txt", e);
            }
        }
    }

    // ---------------------------------------------------------------- for others

    @Override
    public boolean available() {
        return on() && purse != null;
    }

    @Override
    public long get(UUID player) {
        Purse p = purse;
        return p == null ? 0 : p.get(player);
    }

    @Override
    public boolean has(UUID player, long amount) {
        return get(player) >= amount;
    }

    @Override
    public boolean take(UUID player, long amount, String reason) {
        return amount >= 0 && change(player, null, -amount, false, "plugin", reason) >= 0;
    }

    @Override
    public boolean give(UUID player, long amount, String reason) {
        return amount >= 0 && change(player, null, amount, false, "plugin", reason) >= 0;
    }

    /** What everybody has. */
    public Map<UUID, Long> all() {
        Purse p = purse;
        return p == null ? Collections.emptyMap() : p.all();
    }

    /** The name somebody was seen with, or null. */
    public String nameOf(UUID player) {
        Purse p = purse;
        return p == null ? null : p.name(player);
    }

    public String number(long sum) {
        return Numbers.of(sum, separator);
    }

    /** With colour and symbol, codes like &#RRGGBB are still in it. */
    private String show(long sum) {
        return format.replace("{sum}", number(sum)).replace("{name}", name);
    }

    /** @param sum what is added, or with "set" what he has then. @return what he has now, -1 = nothing has changed */
    private long change(UUID id, String who, long sum, boolean set, String by, String reason) {
        Purse p = purse;
        if (p == null || !on()) {
            return -1;
        }
        Player online = who == null ? Bukkit.getPlayer(id) : null;
        String called = who != null ? who : online == null ? null : online.getName();
        long before;
        long after;
        try {
            synchronized (p) { // what was before must fit
                before = p.get(id);
                after = set ? p.set(id, called, sum, by, reason) : p.add(id, called, sum, by, reason);
            }
        } catch (IOException e) {
            plugin.trouble("data/rubies.txt", e);
            return -1;
        }
        if (after >= 0 && after != before) {
            Bukkit.getPluginManager().callEvent(new RubiesChangeEvent(id, before, after, reason == null ? "" : reason));
        }
        return after;
    }

    // ---------------------------------------------------------------- commands

    private Collection<String> words(CommandSender s, String[] a) {
        boolean admin = s.hasPermission(ADMIN);
        String first = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 1) {
            List<String> out = new java.util.ArrayList<>(Collections.singletonList("top"));
            if (admin) {
                out.addAll(Arrays.asList("give", "take", "set"));
            }
            if (pay) {
                out.add("pay");
            }
            if (s.hasPermission(OTHERS)) {
                Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
            }
            return out;
        }
        return a.length == 2 && (admin && Arrays.asList("give", "take", "set").contains(first) || pay && first.equals("pay")) ? null : Collections.emptyList();
    }

    private void command(CommandSender s, String[] a) {
        String word = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (word) {
            case "":
                if (!(s instanceof Player)) {
                    throw new Commands.Usage();
                }
                plugin.messages().send(s, "rubies.yours", "sum", show(get(((Player) s).getUniqueId())), "name", name);
                return;
            case "top":
                if (plugin.modules().on("stats")) {
                    plugin.commands().dispatch(s, "top", a.length > 1 ? new String[] {"rubies", a[1]} : new String[] {"rubies"});
                } else {
                    plugin.messages().send(s, "command.module-off", "module", "stats");
                }
                return;
            case "pay":
                if (!pay || !(s instanceof Player)) {
                    plugin.messages().send(s, pay ? "command.players-only" : "rubies.pay-off");
                } else if (a.length < 3) {
                    throw new Commands.Usage();
                } else {
                    pay((Player) s, a[1], a[2]);
                }
                return;
            case "give":
            case "take":
            case "set":
                admin(s, word, a);
                return;
            default:
                if (!s.hasPermission(OTHERS)) {
                    plugin.messages().send(s, "command.no-permission", "permission", OTHERS);
                    return;
                }
                OfflinePlayer o = plugin.names().find(a[0]);
                plugin.messages().send(s, o == null ? "rubies.nobody" : "rubies.his", "player", Messages.literal(a[0]), "sum", o == null ? "" : show(get(o.getUniqueId())), "name", name);
        }
    }

    /** -1 = not a number of rubies. */
    static long sum(String text) {
        return text.matches("\\d{1,13}") && Long.parseLong(text) <= Purse.MOST ? Long.parseLong(text) : -1;
    }

    /** A shop may give something to somebody who has never been here: then under the UUID this server will give him. */
    private UUID who(String player) {
        OfflinePlayer o = plugin.names().find(player);
        if (o != null) {
            return o.getUniqueId();
        }
        return Bukkit.getOnlineMode() || !player.matches("[A-Za-z0-9_.*-]{1,16}") ? null : UUID.nameUUIDFromBytes(("OfflinePlayer:" + player).getBytes(StandardCharsets.UTF_8));
    }

    private void admin(CommandSender s, String word, String[] a) {
        if (!s.hasPermission(ADMIN)) {
            plugin.messages().send(s, "command.no-permission", "permission", ADMIN);
            return;
        }
        if (a.length < 3) {
            throw new Commands.Usage();
        }
        long sum = sum(a[2]);
        if (sum < 0 || sum == 0 && !word.equals("set")) {
            plugin.messages().send(s, "command.number", "text", Messages.literal(a[2]));
            return;
        }
        UUID id = who(a[1]);
        if (id == null) {
            plugin.messages().send(s, "rubies.nobody", "player", Messages.literal(a[1]));
            return;
        }
        String reason = a.length > 3 ? String.join(" ", Arrays.copyOfRange(a, 3, a.length)) : word;
        OfflinePlayer known = plugin.names().find(a[1]);
        String called = known == null || known.getName() == null ? a[1] : known.getName();
        long after = change(id, called, word.equals("take") ? -sum : sum, word.equals("set"), s.getName(), reason);
        plugin.messages().send(s, after < 0 ? word.equals("take") ? "rubies.his-too-few" : "rubies.failed" : "rubies.his", "player", Messages.literal(a[1]), "sum", show(after < 0 ? get(id) : after), "name", name);
        Player online = Bukkit.getPlayer(id);
        if (after >= 0 && online != null && online != s && word.equals("give")) {
            plugin.messages().send(online, "rubies.got", "sum", show(sum), "name", name, "all", show(after));
        }
    }

    private void pay(Player p, String to, String text) {
        Player o = Bukkit.getPlayerExact(to);
        long sum = sum(text);
        Purse box = purse;
        if (o == null || !p.canSee(o) || o == p) {
            plugin.messages().send(p, o == p ? "rubies.self" : "command.no-player", "player", Messages.literal(to));
        } else if (sum < payMin) {
            plugin.messages().send(p, "rubies.too-little", "min", show(payMin));
        } else if (box != null) {
            long had;
            long his;
            boolean ok;
            try {
                synchronized (box) {
                    had = box.get(p.getUniqueId());
                    his = box.get(o.getUniqueId());
                    ok = box.pay(p.getUniqueId(), p.getName(), o.getUniqueId(), o.getName(), sum);
                }
            } catch (IOException e) {
                plugin.trouble("data/rubies.txt", e);
                plugin.messages().send(p, "rubies.failed");
                return;
            }
            if (!ok) {
                plugin.messages().send(p, "rubies.not-enough", "sum", show(had));
                return;
            }
            Bukkit.getPluginManager().callEvent(new RubiesChangeEvent(p.getUniqueId(), had, had - sum, "pay"));
            Bukkit.getPluginManager().callEvent(new RubiesChangeEvent(o.getUniqueId(), his, his + sum, "pay"));
            plugin.messages().send(p, "rubies.paid", "player", o.getName(), "sum", show(sum));
            plugin.messages().send(o, "rubies.paid-you", "player", p.getName(), "sum", show(sum));
        }
    }
}
