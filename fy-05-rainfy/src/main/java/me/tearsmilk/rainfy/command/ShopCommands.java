package me.tearsmilk.rainfy.command;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.economy.BuiltInEconomy;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.shop.MenuExporter;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/** shop, buy, balance, eco, export. */
public final class ShopCommands {

    private final RainFyPlugin plugin;

    public ShopCommands(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void register(RainCommand c) {
        c.add("shop", "rainfy.shop", this::shop, (s, a) -> a.length == 2 && s.hasPermission("rainfy.others") ? CoreCommands.players() : none());
        c.add("buy", "rainfy.buy", this::buy, this::completeBuy);
        c.add("balance", "rainfy.shop", (s, a) -> balance(s), null);
        c.add("eco", "rainfy.eco", this::eco, (s, a) -> a.length == 2 ? Arrays.asList("give", "take", "set", "balance")
                : a.length == 3 ? CoreCommands.players() : a.length == 4 && !a[1].equalsIgnoreCase("balance") ? Arrays.asList("100", "1000", "10000") : none());
        c.add("export", "rainfy.export", this::export, (s, a) -> a.length == 2 ? Arrays.asList("deluxemenus", "chestcommands", "economyshopgui") : none());
    }

    /** /rain shop [player] */
    private void shop(CommandSender s, String[] a) {
        Player target = a.length > 1 && s.hasPermission("rainfy.others") ? Bukkit.getPlayerExact(a[1]) : s instanceof Player ? (Player) s : null;
        if (target == null) {
            plugin.messages().send(s, a.length > 1 ? "general.no-player" : "general.player-only");
        } else if (!plugin.shop().purchases().enabled()) {
            plugin.messages().send(s, "shop.closed");
        } else {
            plugin.sched().entity(target, () -> plugin.shop().gui().open(target, 0, 0));
        }
    }

    /** /rain buy id [zone|-] [player]; the last one is for menus that run commands from the console */
    private void buy(CommandSender s, String[] a) {
        if (a.length < 2) {
            plugin.messages().send(s, "shop.usage");
            return;
        }
        boolean other = a.length > 3 && s.hasPermission("rainfy.others");
        Player buyer = other ? Bukkit.getPlayerExact(a[3]) : s instanceof Player ? (Player) s : null;
        if (buyer == null) {
            plugin.messages().send(s, other ? "general.no-player" : "general.player-only");
            return;
        }
        Rain rain = plugin.rains().get(a[1]);
        if (rain == null) {
            plugin.messages().send(s, "start.unknown-rain", "rain", a[1]);
            return;
        }
        String zone = a.length > 2 && !a[2].equals("-") ? a[2] : null;
        plugin.sched().run(buyer, () -> plugin.shop().purchases().buy(buyer, rain, zone));
    }

    private List<String> completeBuy(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 2) {
            for (Rain r : plugin.shop().purchases().sold()) {
                out.add(r.id);
            }
        } else if (a.length == 3 && plugin.rains().get(a[1]) != null) {
            out.addAll(plugin.shop().purchases().zones(plugin.rains().get(a[1])));
            out.add("-");
        } else if (a.length == 4 && s.hasPermission("rainfy.others")) {
            out.addAll(CoreCommands.players());
        }
        return out;
    }

    private void balance(CommandSender s) {
        if (!(s instanceof Player)) {
            plugin.messages().send(s, "general.player-only");
            return;
        }
        Economy e = plugin.economy().resolve(null);
        plugin.messages().send(s, e == null ? "shop.no-economy" : "eco.balance", "player", s.getName(),
                "balance", e == null ? "" : plugin.economy().money(e, e.balance((Player) s)));
    }

    private void eco(CommandSender s, String[] a) {
        BuiltInEconomy eco = plugin.economy().builtIn();
        String action = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (a.length < 3 || !Arrays.asList("give", "take", "set", "balance").contains(action)) {
            plugin.messages().send(s, "eco.usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(a[2]);
        if (target == null) {
            plugin.messages().send(s, "general.no-player");
            return;
        }
        if (eco.closed(target) && !(action.equals("set") && eco.available())) {
            plugin.messages().send(s, "eco.closed", "player", target.getName());
            return;
        }
        double amount = -1;
        try {
            amount = a.length > 3 ? Double.parseDouble(a[3]) : -1;
        } catch (NumberFormatException ignored) {
            // refused below like a negative number
        }
        boolean ok = action.equals("balance") || (action.equals("give") ? eco.deposit(target, amount)
                : action.equals("take") ? eco.withdraw(target, amount) : eco.set(target, amount));
        plugin.messages().send(s, ok ? "eco.balance" : "eco.refused", "player", target.getName(),
                "balance", plugin.economy().money(eco, eco.balance(target)));
        Economy used = plugin.economy().resolve(null);
        if (used != eco) {
            plugin.messages().send(s, "eco.not-used", "economy", used == null ? "-" : used.id());
        }
    }

    private void export(CommandSender s, String[] a) {
        MenuExporter.Target target;
        try {
            target = MenuExporter.Target.valueOf(a.length > 1 ? a[1].toUpperCase(Locale.ROOT) : "");
        } catch (IllegalArgumentException e) {
            plugin.messages().send(s, "export.usage");
            return;
        }
        try {
            plugin.messages().send(s, "export.done", "file", plugin.shop().exporter().export(target).getPath());
            plugin.messages().send(s, "export." + target.name().toLowerCase(Locale.ROOT));
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write the menu", e);
            plugin.messages().send(s, "general.error");
        }
    }

    private static List<String> none() {
        return Collections.emptyList();
    }
}
