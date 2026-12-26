package me.tearsmilk.chestfy.command;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.chest.SlotService;
import me.tearsmilk.chestfy.storage.BrokenStorageException;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** /cfy give-slots, take-slots, set-slots, slots and import. Players may be offline, senders may be the console. */
final class SlotCommands {

    /** Changes the storage under its lock. @return how many slots were really given or taken */
    private interface Change {
        int apply(SlotService slots, Storage storage, int amount);
    }

    private final ChestFyPlugin plugin;
    private final ChestCommand command;

    SlotCommands(ChestFyPlugin plugin, ChestCommand command) {
        this.plugin = plugin;
        this.command = command;
        command.add("give-slots", new Edit("give", 1, SlotService::give));
        command.add("take-slots", new Edit("take", 1, SlotService::take));
        command.add("set-slots", new Edit("set", 0, (slots, storage, total) -> {
            slots.total(storage, total);
            return total;
        }));
        command.add("slots", new Sub() {
            @Override
            public String permission() {
                return null;
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                info(sender, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return args.length == 1 && sender.hasPermission("chestfy.admin") ? null : Collections.emptyList();
            }
        });
        command.add("import", new Sub() {
            @Override
            public String permission() {
                return "chestfy.admin";
            }

            @Override
            public void run(CommandSender sender, String[] args) {
                int players = 0;
                for (Player player : Bukkit.getOnlinePlayers()) {
                    plugin.sched().entity(player, () -> plugin.sessions().importVanilla(player), () -> { });
                    players++;
                }
                plugin.messages().send(sender, "import.started", "players", String.valueOf(players));
            }
        });
    }

    /** give-slots, take-slots and set-slots differ only in one number. */
    private final class Edit implements Sub {
        private final String kind;
        private final int least;
        private final Change change;

        Edit(String kind, int least, Change change) {
            this.kind = kind;
            this.least = least;
            this.change = change;
        }

        @Override
        public String permission() {
            return "chestfy.admin";
        }

        @Override
        public void run(CommandSender sender, String[] args) {
            int amount = args.length == 2 ? number(args[1]) : -1;
            if (amount < least || amount > Storage.MAX) {
                plugin.messages().send(sender, "slots.usage-" + kind);
                return;
            }
            command.target(sender, args[0], owner -> {
                UUID id = owner.getUniqueId();
                int[] done = new int[1];
                plugin.slots().edit(id, storage -> done[0] = change.apply(plugin.slots(), storage, amount)).whenComplete((slots, error) -> {
                    if (error != null) {
                        failed(sender, args[0], error);
                        return;
                    }
                    String total = String.valueOf(slots);
                    plugin.getLogger().info(sender.getName() + ": " + kind + "-slots " + args[0] + " " + amount + ", slots now: " + total);
                    // The limit, too few own slots or a rank may leave another result than the one asked for.
                    boolean partly = kind.equals("set") ? slots != amount : done[0] != amount;
                    command.answer(sender, () -> plugin.messages().send(sender, "slots." + kind + (partly ? "-partly" : ""),
                            "player", args[0], "amount", String.valueOf(done[0]), "asked", String.valueOf(amount), "slots", total));
                    Player online = kind.equals("give") && done[0] > 0 ? Bukkit.getPlayer(id) : null;
                    if (online != null) {
                        plugin.sched().entity(online, () -> plugin.messages().send(online, "slots.received",
                                "amount", String.valueOf(done[0]), "slots", total), () -> { });
                    }
                });
            });
        }

        @Override
        public List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? null : args.length == 2 ? Arrays.asList("1", "9", "27", "45") : Collections.emptyList();
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length > 0 && !sender.hasPermission("chestfy.admin")) {
            plugin.messages().send(sender, "general.no-permission");
        } else if (args.length > 0) {
            command.target(sender, args[0], owner -> info(sender, args[0], owner.getUniqueId()));
        } else if (sender instanceof Player) {
            info(sender, sender.getName(), ((Player) sender).getUniqueId());
        } else {
            plugin.messages().send(sender, "slots.usage");
        }
    }

    private void info(CommandSender sender, String name, UUID id) {
        plugin.storages().with(id, storage -> {
            int slots = plugin.slots().capacity(storage);
            return new String[] {"player", name, "slots", String.valueOf(slots), "used", String.valueOf(storage.used()),
                    "free", String.valueOf(Math.max(0, slots - storage.used())), "start", String.valueOf(plugin.settings().startSlots),
                    "bought", String.valueOf(storage.purchased()), "given", String.valueOf(storage.extra() - storage.purchased()),
                    "permission", String.valueOf(storage.permission())};
        }).whenComplete((values, error) -> {
            if (error != null) {
                failed(sender, name, error);
            } else {
                command.answer(sender, () -> plugin.messages().send(sender, "slots.info", values));
            }
        });
    }

    private void failed(CommandSender sender, String name, Throwable error) {
        command.answer(sender, () -> plugin.messages().send(sender,
                error instanceof BrokenStorageException ? "slots.broken" : "slots.failed", "player", name));
    }

    /** A whole number, or -1. */
    static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
