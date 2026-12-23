package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.command.Sub;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /volcano item save|give|remove|list, /volcano seed give. */
final class LootCommands {

    private final VolcanoFyPlugin plugin;
    private final LootModule loot;

    private LootCommands(VolcanoFyPlugin plugin, LootModule loot) {
        this.plugin = plugin;
        this.loot = loot;
    }

    static void register(VolcanoFyPlugin plugin, LootModule loot) {
        LootCommands c = new LootCommands(plugin, loot);
        plugin.commands().add(new Sub("item", "volcanofy.admin") {
            @Override
            public void run(CommandSender sender, String[] args) {
                c.item(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return args.length == 1 ? Arrays.asList("save", "give", "remove", "list")
                        : args.length == 2 ? new ArrayList<>(loot.saved().names())
                        : args.length == 3 && args[0].equalsIgnoreCase("give") ? players()
                        : args.length == 3 && args[0].equalsIgnoreCase("save") ? new ArrayList<>(loot.tables().ids()) : Collections.emptyList();
            }
        });
        plugin.commands().add(new Sub("seed", "volcanofy.admin") {
            @Override
            public void run(CommandSender sender, String[] args) {
                c.seed(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                List<String> ids = new ArrayList<>();
                loot.seeds().all().forEach(s -> ids.add(s.id));
                return args.length == 1 ? Collections.singletonList("give") : args.length == 2 ? players() : args.length == 3 ? ids : Collections.emptyList();
            }
        });
    }

    private static List<String> players() {
        List<String> out = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        return out;
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    private static int amount(String[] args, int at) {
        return args.length > at && args[at].matches("\\d{1,4}") ? Math.max(1, Math.min(2304, Integer.parseInt(args[at]))) : 1;
    }

    private void item(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String name = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (word.equals("list")) {
            Collection<String> all = loot.saved().names();
            say(sender, all.isEmpty() ? "item-cmd.none" : "item-cmd.list", "names", String.join(", ", all));
        } else if (word.equals("save") && name.matches("[a-z0-9_-]{1,32}")) {
            if (!(sender instanceof Player)) {
                say(sender, "command.players-only");
                return;
            }
            ItemStack hand = ((Player) sender).getInventory().getItemInMainHand().clone();
            if (hand.getType().isAir()) {
                say(sender, "item-cmd.empty-hand");
                return;
            }
            LootTable table = args.length > 2 ? loot.tables().get(args[2]) : null;
            if (args.length > 2 && table == null) {
                say(sender, "item-cmd.no-list", "list", args[2], "lists", String.join(", ", loot.tables().ids()));
                return;
            }
            int amount = hand.getAmount();
            hand.setAmount(1);
            loot.saved().set(name, hand);
            if (table == null) {
                say(sender, "item-cmd.saved", "name", name);
            } else {
                loot.tables().addSaved(table.id, name, amount);
                say(sender, "item-cmd.saved-into", "name", name, "list", table.id);
            }
        } else if (word.equals("remove") && !name.isEmpty()) {
            boolean had = loot.saved().names().contains(name);
            if (had) {
                loot.saved().set(name, null);
            }
            say(sender, had ? "item-cmd.removed" : "item-cmd.unknown", "name", name);
        } else if (word.equals("give") && !name.isEmpty()) {
            ItemStack item = loot.saved().get(name);
            Player to = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player ? (Player) sender : null;
            if (item == null) {
                say(sender, "item-cmd.unknown", "name", name);
            } else {
                give(sender, to, item, amount(args, 3), args.length > 2 ? args[2] : "?");
            }
        } else {
            say(sender, "help.item");
        }
    }

    private void seed(CommandSender sender, String[] args) {
        if (args.length < 2 || !args[0].equalsIgnoreCase("give")) {
            say(sender, "help.seed");
            return;
        }
        Seeds.Seed seed = loot.seeds().get(args.length > 2 ? args[2] : "random");
        if (seed == null) {
            say(sender, "command.no-kind", "id", args[2]);
            return;
        }
        give(sender, Bukkit.getPlayerExact(args[1]), loot.seeds().item(seed, 1), amount(args, 3), args[1]);
    }

    /** Through the storage: what does not fit waits there. */
    private void give(CommandSender sender, Player to, ItemStack one, int amount, String name) {
        if (to == null) {
            say(sender, "item-cmd.no-player", "player", name);
            return;
        }
        List<Claim> all = new ArrayList<>();
        for (int left = amount; left > 0; left -= one.getMaxStackSize()) {
            ItemStack part = one.clone();
            part.setAmount(Math.min(left, one.getMaxStackSize()));
            all.add(Claim.item(Claims.newId(), to.getUniqueId(), part, plugin.messages().plain("item-cmd.source")));
        }
        loot.give(to.getUniqueId(), all);
        say(sender, "item-cmd.given", "player", to.getName(), "item", Names.of(plugin, one), "amount", String.valueOf(amount));
    }
}
