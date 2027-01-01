package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.axe.ServerBlocks;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.select.Selections;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/** /rg */
final class ClaimCommands {

    private static final List<String> WORDS = Arrays.asList("menu", "wand", "claim", "info", "list", "show", "add", "kick", "owner", "flag", "home", "sethome", "rename", "resize", "remove", "blocks");
    private static final List<String> ADMIN_WORDS = Arrays.asList("priority", "world", "bypass", "give");

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    private final ClaimMenus menus;

    ClaimCommands(ClaimsModule claims, StartyFyPlugin plugin, ClaimMenus menus) {
        this.claims = claims;
        this.plugin = plugin;
        this.menus = menus;
        menus.commands = this;
    }

    void register() {
        claims.cmd("rg", "region", "claims").everyone().run(this::run).complete(this::words);
        new PsCommand(claims, plugin, this).register();
    }

    private void tell(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    void run(CommandSender s, String[] a) {
        String word = a.length == 0 ? "menu" : a[0].toLowerCase(Locale.ROOT);
        String[] rest = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        if (word.equals("give")) {
            give(s, rest);
            return;
        }
        if (word.equals("info") && rest.length > 0) {
            Claim c = claims.index().byName(rest[0]);
            if (c == null) {
                tell(s, "claims.unknown", "claim", Messages.literal(rest[0]));
            } else {
                claims.visits.info(s, c);
            }
            return;
        }
        if (!(s instanceof Player)) {
            tell(s, "claims.console");
            return;
        }
        Player p = (Player) s;
        switch (word) {
            case "menu": menus.open(p); return;
            case "wand":
                p.getInventory().addItem(claims.selections().wand(p, claims.wand)).values().forEach(i -> p.getWorld().dropItem(p.getLocation(), i));
                tell(p, "claims.wand");
                return;
            case "claim": case "create": claim(p, rest); return;
            case "info": with(p, null, false, c -> claims.visits.info(p, c)); return;
            case "list": list(p, rest); return;
            case "show": with(p, word(rest, 0), false, c -> {
                claims.visits.show(p, c);
                tell(p, "claims.shown", "claim", c.name);
            }); return;
            case "add": case "kick": case "owner": people(p, word, rest); return;
            case "flag": flag(p, rest); return;
            case "home": with(p, rest.length > 0 ? rest[0] : own(p), false, c -> home(p, c)); return;
            case "sethome": with(p, null, true, c -> {
                Location l = p.getLocation();
                c.home = new double[] {l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()};
                claims.save();
                claims.syncGroup(c);
                tell(p, "claims.home-set", "claim", c.name);
            }); return;
            case "rename": need(rest, 1); with(p, word(rest, 1), true, c -> rename(p, c, rest[0])); return;
            case "resize": with(p, word(rest, 0), true, c -> resize(p, c)); return;
            case "remove": case "delete": with(p, word(rest, 0), true, c -> menus.sure(p, c)); return;
            case "blocks": case "shop": menus.shop(p); return;
            case "priority": need(rest, 1); if (admin(p, ClaimsModule.ADMIN)) {
                with(p, word(rest, 1), true, c -> priority(p, c, rest[0]));
            } return;
            case "world": if (admin(p, ClaimsModule.ADMIN)) {
                world(p, rest);
            } return;
            case "bypass": if (admin(p, ClaimsModule.BYPASS)) {
                tell(p, claims.toggleFree(p) ? "claims.bypass-on" : "claims.bypass-off");
            } return;
            default: throw new Commands.Usage();
        }
    }

    private static String word(String[] a, int i) {
        return i < a.length ? a[i] : null;
    }

    private static void need(String[] a, int n) {
        if (a.length < n) {
            throw new Commands.Usage();
        }
    }

    private boolean admin(Player p, String permission) {
        if (!p.hasPermission(permission)) {
            tell(p, "command.no-permission", "permission", permission);
            return false;
        }
        return true;
    }

    /** The only claim of a player, for /rg home without a name. */
    private String own(Player p) {
        List<Claim> all = claims.of(p.getUniqueId(), true);
        return all.isEmpty() ? null : all.get(0).name;
    }

    boolean manages(Player p, Claim c) {
        return c.owns(p.getUniqueId()) || p.hasPermission(ClaimsModule.ADMIN);
    }

    /** @param name null = where he stands. @param change only for owners and admins */
    void with(Player p, String name, boolean change, Consumer<Claim> code) {
        Claim c = name == null ? claims.at(p.getLocation()) : claims.index().byName(name);
        if (c == null) {
            tell(p, name == null ? "claims.nobody-here" : "claims.unknown", "claim", name == null ? "" : Messages.literal(name));
        } else if (change && !manages(p, c)) {
            tell(p, "claims.not-yours", "claim", c.name);
        } else {
            code.accept(c);
        }
    }

    // ---------------------------------------------------------------- making and changing

    /** What is marked with our wand, or with the one of WorldEdit. */
    private Box marked(Player p) {
        Box b = claims.selections().box(p);
        if (b == null) {
            b = ForeignSelection.of(p);
        }
        if (b == null) {
            tell(p, "claims.no-selection");
            return null;
        }
        int bottom = ServerBlocks.minY(p.getWorld());
        int top = p.getWorld().getMaxHeight() - 1;
        if (claims.fullHeight) {
            return new Box(b.x1, bottom, b.z1, b.x2, top, b.z2);
        }
        if (b.height() < claims.least && claims.flatDown + claims.flatUp > 0) { // two corners on the ground, as everybody does it first
            return new Box(b.x1, Math.max(bottom, b.y1 - claims.flatDown), b.z1, b.x2, Math.min(top, b.y2 + claims.flatUp), b.z2);
        }
        return b;
    }

    private void claim(Player p, String[] a) {
        need(a, 1);
        if (!admin(p, "startyfy.claims.create")) {
            return;
        }
        Box b = marked(p);
        if (b != null && claims.make(p, a[0], p.getWorld(), b, null, null) != null) {
            claims.selections().clear(p);
        }
    }

    private void resize(Player p, Claim c) {
        if (c.block != null) {
            tell(p, "claims.block-size");
            return;
        }
        Box b = marked(p);
        if (b == null) {
            return;
        }
        if (!p.getWorld().getName().equals(c.world)) {
            tell(p, "claims.other-world");
            return;
        }
        synchronized (claims) {
            if (claims.fits(p, p.getWorld(), b, c)) {
                Claim now = c.moved(c.name, b);
                if (claims.index().replace(c, now)) {
                    claims.save();
                    tell(p, "claims.resized", ClaimsModule.with(claims.selections().size(b), "claim", c.name));
                    claims.visits.show(p, now);
                    claims.selections().clear(p);
                }
            }
        }
    }

    void rename(Player p, Claim c, String name) {
        if (!ClaimsModule.NAME.matcher(name).matches() || name.equalsIgnoreCase(ClaimsModule.GLOBAL) || Flag.of(name) != null) {
            tell(p, "claims.bad-name");
            return;
        }
        synchronized (claims) {
            if (claims.index().replace(c, c.moved(name, c.box))) {
                claims.save();
                tell(p, "claims.renamed", "old", c.name, "claim", name);
            } else {
                tell(p, "claims.name-taken", "claim", name);
            }
        }
    }

    private void priority(Player p, Claim c, String text) {
        try {
            c.priority = Integer.parseInt(text);
            claims.save();
            tell(p, "claims.priority", "claim", c.name, "value", String.valueOf(c.priority));
        } catch (NumberFormatException e) {
            throw new Commands.Usage();
        }
    }

    void home(Player p, Claim c) {
        if (!c.has(p.getUniqueId()) && !p.hasPermission(ClaimsModule.ADMIN)) {
            tell(p, "claims.not-yours", "claim", c.name);
            return;
        }
        World w = Bukkit.getWorld(c.world);
        double[] h = c.home;
        if (w == null || h == null) {
            tell(p, "claims.no-home", "claim", c.name);
            return;
        }
        plugin.travel().go(p, new Location(w, h[0], h[1], h[2], (float) h[3], (float) h[4]), null);
    }

    private void list(Player p, String[] a) {
        if (a.length > 0 && admin(p, ClaimsModule.ADMIN)) {
            person(p, a[0], (id, name) -> tell(p, "claims.list", "player", Messages.literal(name), "names", names(claims.of(id, false))));
        } else if (a.length == 0) {
            tell(p, "claims.list", "player", Messages.literal(p.getName()), "names", names(claims.of(p.getUniqueId(), false)));
        }
    }

    private String names(List<Claim> all) {
        List<String> out = new ArrayList<>();
        all.forEach(c -> out.add(c.name));
        return out.isEmpty() ? plugin.messages().raw("claims.nobody", "-") : String.join(", ", out);
    }

    // ---------------------------------------------------------------- people

    interface Found {
        void with(UUID id, String name);
    }

    /** Somebody who was on the server at least once.*/
    private void person(Player p, String name, Found code) {
        OfflinePlayer who = plugin.names().find(name);
        if (who == null || who.getName() == null) {
            tell(p, "claims.no-player", "player", Messages.literal(name));
        } else {
            code.with(who.getUniqueId(), who.getName());
        }
    }

    private void people(Player p, String what, String[] a) {
        need(a, 1);
        if (what.equals("owner")) {
            boolean add = a[0].equalsIgnoreCase("add");
            if (a.length < 2 || !add && !a[0].equalsIgnoreCase("kick")) {
                throw new Commands.Usage();
            }
            with(p, word(a, 2), true, c -> change(p, c, a[1], true, add));
        } else {
            with(p, word(a, 1), true, c -> change(p, c, a[0], false, what.equals("add")));
        }
    }

    void change(Player p, Claim c, String name, boolean owner, boolean add) {
        person(p, name, (id, real) -> {
            if (claims.index().byName(c.name) != c || !manages(p, c)) {
                return; // it has changed while the name was looked up
            }
            if (!add && owner && c.owners().size() == 1 && c.owns(id) && !p.hasPermission(ClaimsModule.ADMIN)) {
                tell(p, "claims.last-owner");
                return;
            }
            boolean done = owner ? c.owner(id, add) : c.member(id, add);
            if (done) {
                claims.remember(id, real);
                claims.save();
                claims.syncGroup(c);
            }
            tell(p, done ? "claims." + (owner ? "owner" : "member") + (add ? "-added" : "-removed") : add ? "claims.already" : "claims.not-in",
                    "player", Messages.literal(real), "claim", c.name);
        });
    }

    // ---------------------------------------------------------------- flags

    private void flag(Player p, String[] a) {
        need(a, 1);
        boolean named = Flag.of(a[0]) == null;
        String[] rest = named ? Arrays.copyOfRange(a, 1, a.length) : a;
        if (rest.length == 0) {
            throw new Commands.Usage();
        }
        Flag f = Flag.of(rest[0]);
        if (f == null) {
            tell(p, "claims.no-flag", "flag", Messages.literal(rest[0]), "flags", flagNames());
            return;
        }
        if (rest.length == 1) {
            throw new Commands.Usage();
        }
        with(p, named ? a[0] : null, true, c -> set(p, c, f, String.join(" ", Arrays.copyOfRange(rest, 1, rest.length))));
    }

    static String flagNames() {
        List<String> out = new ArrayList<>();
        for (Flag f : Flag.values()) {
            out.add(f.id);
        }
        return String.join(", ", out);
    }

    boolean mayChange(Player p, Flag f) {
        return claims.owned.contains(f) || p.hasPermission(ClaimsModule.ADMIN) || p.hasPermission("startyfy.claims.flag." + f.id);
    }

    /** @param value allow, deny, reset or a text */
    void set(Player p, Claim c, Flag f, String value) {
        if (!mayChange(p, f)) {
            tell(p, "command.no-permission", "permission", "startyfy.claims.flag." + f.id);
            return;
        }
        String v = value.toLowerCase(Locale.ROOT);
        if (v.equals("reset") || v.equals("clear")) {
            c.flag(f, null);
        } else if (f.text) {
            c.flag(f, value.length() > 100 ? value.substring(0, 100) : value);
        } else if (v.equals("allow") || v.equals("deny")) {
            c.flag(f, v);
        } else {
            tell(p, "claims.flag-value");
            return;
        }
        claims.save();
        claims.syncGroup(c);
        String now = c.flag(f);
        tell(p, "claims.flag-set", "flag", f.id, "claim", c.name,
                "value", f.text && now != null ? Messages.literal(now) : plugin.messages().raw("claims.value." + (now == null ? "reset" : now), v));
    }

    private void world(Player p, String[] a) {
        Claim g = claims.global(p.getWorld().getName());
        if (a.length == 0) {
            menus.flags(p, g);
            return;
        }
        if (a.length == 2 && (a[0].equalsIgnoreCase("add") || a[0].equalsIgnoreCase("kick"))) {
            person(p, a[1], (id, real) -> {
                claims.remember(id, real);
                boolean add = a[0].equalsIgnoreCase("add");
                boolean done = g.member(id, add);
                claims.save();
                tell(p, done ? add ? "claims.member-added" : "claims.member-removed" : add ? "claims.already" : "claims.not-in", "player", Messages.literal(real), "claim", p.getWorld().getName());
            });
            return;
        }
        Flag f = Flag.of(a[0]);
        if (f == null || f.text || a.length < 2) {
            throw new Commands.Usage();
        }
        set(p, g, f, a[1]);
    }

    // ---------------------------------------------------------------- private blocks

    private void give(CommandSender s, String[] a) {
        if (!s.hasPermission(ClaimsModule.ADMIN)) {
            tell(s, "command.no-permission", "permission", ClaimsModule.ADMIN);
            return;
        }
        need(a, 2);
        Player to = Bukkit.getPlayerExact(a[0]);
        PrivateBlocks.Kind k = claims.blocks.kind(a[1]);
        if (to == null || k == null) {
            tell(s, to == null ? "command.no-player" : "claims.no-kind", "player", Messages.literal(a[0]), "kind", Messages.literal(a[1]));
            return;
        }
        int n = 1;
        try {
            n = a.length > 2 ? Math.max(1, Math.min(64, Integer.parseInt(a[2]))) : 1;
        } catch (NumberFormatException e) {
            throw new Commands.Usage();
        }
        ItemStack item = claims.blocks.item(k, to);
        item.setAmount(n);
        plugin.sched().with(to, () -> to.getInventory().addItem(item).values().forEach(i -> to.getWorld().dropItem(to.getLocation(), i)));
        tell(s, "claims.given", "player", Messages.literal(to.getName()), "kind", k.id, "count", String.valueOf(n));
    }

    // ---------------------------------------------------------------- words while typing

    Collection<String> words(CommandSender s, String[] a) {
        if (a.length == 1) {
            List<String> out = new ArrayList<>(WORDS);
            if (s.hasPermission(ClaimsModule.ADMIN)) {
                out.addAll(ADMIN_WORDS);
            }
            return out;
        }
        String word = a[0].toLowerCase(Locale.ROOT);
        List<String> mine = new ArrayList<>();
        if (s instanceof Player) {
            claims.of(((Player) s).getUniqueId(), false).forEach(c -> mine.add(c.name));
        }
        List<String> flags = Arrays.asList(flagNames().split(", "));
        switch (word) {
            case "add": case "kick": return a.length == 2 ? null : mine;
            case "owner": return a.length == 2 ? Arrays.asList("add", "kick") : a.length == 3 ? null : mine;
            case "flag":
                if (a.length == 2) {
                    List<String> both = new ArrayList<>(flags);
                    both.addAll(mine);
                    return both;
                }
                return a.length == 3 && Flag.of(a[1]) == null ? flags : Arrays.asList("allow", "deny", "reset");
            case "world": return a.length == 2 ? flags : Arrays.asList("allow", "deny", "reset");
            case "give":
                if (a.length == 2) {
                    return null;
                }
                List<String> kinds = new ArrayList<>();
                claims.blocks.kinds().forEach(k -> kinds.add(k.id));
                return a.length == 3 ? kinds : Collections.emptyList();
            case "list": return null;
            case "info": case "show": case "home": case "resize": case "remove": return mine;
            default: return Collections.emptyList();
        }
    }

    Selections selections() {
        return claims.selections();
    }
}
