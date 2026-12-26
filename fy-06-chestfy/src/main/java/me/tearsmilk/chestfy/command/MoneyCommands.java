package me.tearsmilk.chestfy.command;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.economy.BuiltInEconomy;
import me.tearsmilk.chestfy.economy.Economy;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** /cfy buy, balance and eco (the plugin's own money). */
final class MoneyCommands {

    private final ChestFyPlugin plugin;
    private final ChestCommand command;

    MoneyCommands(ChestFyPlugin plugin, ChestCommand command) {
        this.plugin = plugin;
        this.command = command;
        command.add("buy", new Sub() {
            @Override
            public String permission() {
                return "chestfy.buy";
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                buy(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return args.length == 1 ? Arrays.asList("1", "5", "10", "50")
                        : args.length == 2 ? plugin.purchases().currencies() : Collections.emptyList();
            }
        });
        command.add("balance", new Sub() {
            @Override
            public String permission() {
                return null;
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                balance(sender);
            }
        });
        command.add("eco", new Sub() {
            @Override
            public String permission() {
                return "chestfy.admin";
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                eco(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return args.length == 1 ? Arrays.asList("give", "take", "set", "balance") : args.length == 2 ? null : Collections.emptyList();
            }
        });
    }

    /** /cfy buy opens the menu, /cfy buy &lt;amount&gt; [currency] pays at once. */
    private void buy(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.players-only");
        } else if (args.length == 0) {
            plugin.purchases().open((Player) sender, 0, -1);
        } else {
            plugin.purchases().buy((Player) sender, SlotCommands.number(args[0]), args.length > 1 ? args[1] : null, Double.NaN, () -> { });
        }
    }

    private void balance(CommandSender sender) {
        if (!(sender instanceof Player)) {
            plugin.messages().send(sender, "general.players-only");
            return;
        }
        List<String> shown = plugin.purchases().currencies();
        if (shown.isEmpty()) {
            plugin.messages().send(sender, "shop.no-economy");
        }
        for (String id : shown) {
            Economy economy = plugin.economy().resolve(id);
            if (economy != null) {
                plugin.messages().send(sender, "eco.balance", "player", sender.getName(),
                        "balance", plugin.purchases().money(economy, economy.balance((Player) sender)));
            }
        }
    }

    private void eco(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean look = action.equals("balance");
        double amount;
        try {
            amount = args.length == 3 ? Double.parseDouble(args[2]) : -1D;
        } catch (NumberFormatException e) {
            amount = -1D;
        }
        if (!Arrays.asList("give", "take", "set", "balance").contains(action) || args.length != (look ? 2 : 3)
                || !look && !(amount >= 0D && amount <= 1e15)) {
            plugin.messages().send(sender, "eco.usage");
            return;
        }
        double value = amount;
        BuiltInEconomy money = plugin.economy().builtIn();
        command.target(sender, args[1], player -> {
            boolean ok = action.equals("give") ? money.deposit(player, value) : action.equals("take") ? money.withdraw(player, value)
                    : !action.equals("set") || money.set(player, value);
            String balance = plugin.purchases().money(money, money.balance(player));
            if (!look && ok) {
                plugin.getLogger().info(sender.getName() + ": eco " + String.join(" ", args) + ", balance now: " + balance);
                CompletableFuture.runAsync(money::save);
            }
            command.answer(sender, () -> plugin.messages().send(sender, ok ? "eco.balance" : "eco.failed", "player", args[1], "balance", balance));
        });
    }
}
