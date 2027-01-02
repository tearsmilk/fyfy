package me.tearsmilk.systematic.trap;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/** /trap give and /trap reload, for admins. */
public final class TrapCommand implements TabExecutor {

    private final TrapMechanic traps;
    private final BooleanSupplier reload;

    /** @param reload reads all the files of the plugin again; whether they are correct */
    public TrapCommand(TrapMechanic traps, BooleanSupplier reload) {
        this.traps = traps;
        this.reload = reload;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (!s.hasPermission("systematic.trap.admin")) {
            traps.messages().send(s, "command.no-permission");
            return true;
        }
        if (what.equals("reload") && a.length == 1) {
            traps.messages().send(s, reload.getAsBoolean() ? "command.reloaded" : "command.reload-errors");
        } else if (what.equals("give") && a.length >= 2 && a.length <= 4) {
            give(s, a);
        } else {
            traps.messages().sendList(s, "command.usage", "types", String.join(", ", traps.types()));
        }
        return true;
    }

    private void give(CommandSender s, String[] a) {
        Player p = Bukkit.getPlayerExact(a[1]);
        if (p == null) {
            traps.messages().send(s, "command.no-player", "player", a[1]);
            return;
        }
        int at = 2;
        TrapType type = traps.settings().first();
        boolean escape = false;
        if (a.length > at && !a[at].matches("\\d+")) {
            escape = a[at].equalsIgnoreCase("livalka");
            type = escape ? null : traps.settings().type(a[at]);
            if (!escape && type == null) {
                traps.messages().send(s, "command.no-type", "type", a[at], "types", String.join(", ", traps.types()));
                return;
            }
            at++;
        }
        int n = 1;
        if (a.length > at) {
            n = a[at].matches("\\d{1,4}") ? Integer.parseInt(a[at]) : 0;
            if (n < 1 || n > 2304 || a.length > at + 1) {
                traps.messages().send(s, "command.bad-amount", "amount", a[at]);
                return;
            }
        }
        int dropped = 0;
        for (int left = n; left > 0; left -= 64) {
            ItemStack stack = escape ? traps.item().createEscape(Math.min(64, left)) : traps.item().create(type, Math.min(64, left));
            Map<Integer, ItemStack> rest = p.getInventory().addItem(stack);
            for (ItemStack r : rest.values()) {
                dropped += r.getAmount();
                p.getWorld().dropItem(p.getLocation(), r, (Item i) -> i.setOwner(p.getUniqueId()));
            }
        }
        traps.messages().send(s, escape ? "command.given-livalka" : "command.given", "amount", String.valueOf(n), "player", p.getName(),
                "type", escape ? "livalka" : type.id());
        if (dropped > 0) {
            traps.messages().send(s, "command.dropped", "amount", String.valueOf(dropped));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("systematic.trap.admin")) {
            return List.of();
        }
        Stream<String> words = switch (a.length) {
            case 1 -> Stream.of("give", "reload");
            case 2 -> a[0].equalsIgnoreCase("give") ? Bukkit.getOnlinePlayers().stream().map(Player::getName) : Stream.empty();
            case 3 -> a[0].equalsIgnoreCase("give") ? Stream.concat(Stream.concat(traps.types().stream(), Stream.of("livalka")), Stream.of("1", "16", "64")) : Stream.empty();
            case 4 -> a[0].equalsIgnoreCase("give") ? Stream.of("1", "16", "64") : Stream.empty();
            default -> Stream.empty();
        };
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return words.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
