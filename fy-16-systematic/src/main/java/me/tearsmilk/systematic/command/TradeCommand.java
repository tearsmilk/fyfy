package me.tearsmilk.systematic.command;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.exchange.TradeBook;
import me.tearsmilk.systematic.pebble.Pebble;
import me.tearsmilk.systematic.trade.Requests;
import me.tearsmilk.systematic.trade.TradeService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/** /trade: asking, answering, and who wants to be left alone. */
public final class TradeCommand implements TabExecutor {

    private final SystematicPlugin plugin;
    private final TradeService service;
    private final TradeBook book;
    private final Requests requests;

    public TradeCommand(SystematicPlugin plugin, TradeService service, TradeBook book, Requests requests) {
        this.plugin = plugin;
        this.service = service;
        this.book = book;
        this.requests = requests;
    }

    private void say(CommandSender s, String path, String... values) {
        plugin.messages().send(s, path, values);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!(s instanceof Player p)) {
            say(s, "general.only-players");
            return true;
        }
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        try {
            switch (what) {
                case "" -> plugin.messages().sendList(p, "trade.help");
                case "accept", "deny" -> answer(p, a.length > 1 ? a[1] : null, what.equals("accept"));
                case "cancel" -> {
                    if (!service.stop(p)) {
                        say(p, "trade.none");
                    }
                }
                case "toggle" -> {
                    boolean off = !book.off(p.getUniqueId());
                    book.off(p.getUniqueId(), off);
                    say(p, off ? "trade.toggled-off" : "trade.toggled-on");
                }
                case "ignore" -> ignore(p, a.length > 1 ? a[1] : null);
                default -> ask(p, a[0]);
            }
        } catch (IOException e) {
            plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
            say(p, "trade.failed");
        }
        return true;
    }

    private void ignore(Player p, String name) throws IOException {
        OfflinePlayer other = name == null ? null : Bukkit.getPlayerExact(name);
        other = other != null || name == null ? other : Bukkit.getOfflinePlayerIfCached(name);
        if (name == null) {
            plugin.messages().sendList(p, "trade.help");
        } else if (other == null) {
            say(p, "general.no-player", "player", name);
        } else if (other.getUniqueId().equals(p.getUniqueId())) {
            say(p, "trade.self");
        } else {
            boolean yes = !book.ignores(p.getUniqueId(), other.getUniqueId());
            book.ignore(p.getUniqueId(), other.getUniqueId(), yes);
            say(p, yes ? "trade.ignored" : "trade.not-ignored", "player", other.getName() == null ? name : other.getName());
        }
    }

    private void ask(Player p, String name) {
        long now = System.currentTimeMillis();
        Player to = Bukkit.getPlayerExact(name);
        if (to == null || !p.canSee(to)) {
            say(p, "general.not-here", "player", name);
            return;
        }
        UUID me = p.getUniqueId();
        UUID him = to.getUniqueId();
        if (to.equals(p)) {
            say(p, "trade.self");
            return;
        }
        String why = service.session(p) != null ? "trade.busy-self" : service.session(to) != null ? "trade.busy" : service.why(p, to);
        if (why != null) {
            say(p, why, "player", to.getName(), "count", String.valueOf(plugin.tradeSettings().getInt("distance", 16)));
            return;
        }
        if (requests.take(me, him, now)) { // he has asked already
            service.open(to, p);
            return;
        }
        long wait = requests.wait(me, now, plugin.tradeSettings().getLong("cooldown", 5) * 1000);
        if (wait > 0) {
            say(p, "trade.wait", "time", String.valueOf((wait + 999) / 1000));
        } else if (book.off(him) || book.ignores(him, me) || !to.hasPermission("systematic.trade")) { // one text: nobody learns that he is ignored
            say(p, "trade.no-requests", "player", to.getName());
        } else {
            long timeout = Math.max(5, plugin.tradeSettings().getLong("timeout", 60));
            requests.ask(me, him, now, timeout * 1000);
            say(p, "trade.asked", "player", to.getName(), "time", String.valueOf(timeout));
            say(to, "trade.request", "player", p.getName(), "time", String.valueOf(timeout));
            to.sendMessage(button("trade.accept", "/trade accept " + p.getName()).append(Component.text("  ")).append(button("trade.deny", "/trade deny " + p.getName())));
            plugin.sound(to, "request");
        }
    }

    private Component button(String path, String command) {
        return Pebble.component(plugin.messages().raw(path, "[" + path + "]")).clickEvent(ClickEvent.runCommand(command)).hoverEvent(Component.text(command));
    }

    private void answer(Player p, String name, boolean yes) {
        long now = System.currentTimeMillis();
        List<UUID> open = requests.of(p.getUniqueId(), now);
        Player from = name != null ? Bukkit.getPlayerExact(name) : open.isEmpty() ? null : Bukkit.getPlayer(open.get(open.size() - 1));
        if (from == null || !requests.take(p.getUniqueId(), from.getUniqueId(), now)) {
            say(p, "trade.no-request");
        } else if (yes) {
            service.open(from, p);
        } else {
            say(p, "trade.denied-self", "player", from.getName());
            say(from, "trade.denied", "player", p.getName());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        if (!(s instanceof Player p) || a.length == 0 || a.length > 2) {
            return List.of();
        }
        Stream<String> players = Bukkit.getOnlinePlayers().stream().filter(x -> !x.equals(p) && p.canSee(x)).map(Player::getName);
        Stream<String> all = a.length == 1 ? Stream.concat(Stream.of("accept", "deny", "cancel", "toggle", "ignore"), players) : switch (a[0].toLowerCase(Locale.ROOT)) {
            case "accept", "deny" -> requests.of(p.getUniqueId(), System.currentTimeMillis()).stream().map(Bukkit::getPlayer).filter(Objects::nonNull).map(Player::getName);
            case "ignore" -> players;
            default -> Stream.empty();
        };
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return all.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
