package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.motd.Widths;
import me.tearsmilk.startyfy.util.Clicks;
import me.tearsmilk.startyfy.util.Messages;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * /ps: the short way to the claims. Bare /ps is a help screen whose lines explain themselves on hover and write the
 * command on click; info, list, add, remove, addowner, removeowner are its own; every other word is the one of /rg.
 */
final class PsCommand {

    /** Words of /ps, in the order of the help screen (texts: claims.ps.help.WORD). */
    static final List<String> HELP = Arrays.asList("info", "list", "add", "remove", "addowner", "removeowner", "upgrade", "unhide", "merge", "unmerge", "flag", "home", "sethome", "show");
    private static final int CHAT = 320;

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    private final ClaimCommands rg;
    private Widths widths;

    PsCommand(ClaimsModule claims, StartyFyPlugin plugin, ClaimCommands rg) {
        this.claims = claims;
        this.plugin = plugin;
        this.rg = rg;
        try (InputStream in = plugin.getResource("font-widths.txt")) {
            widths = in == null ? null : new Widths(in);
        } catch (IOException | RuntimeException e) {
            widths = null; // the header then stands on the left
        }
    }

    void register() {
        claims.cmd("ps").everyone().perm("startyfy.rg").run(this::run).complete(this::words);
    }

    private void tell(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    private void run(CommandSender s, String[] a) {
        String word = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        String[] rest = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        if (word.equals("help") || word.equals("?")) {
            help(s);
            return;
        }
        if (!(s instanceof Player)) {
            rg.run(s, a); // rg info NAME and rg give work from the console
            return;
        }
        Player p = (Player) s;
        switch (word) {
            case "info":
                rg.with(p, rest.length > 0 ? rest[0] : null, false, c -> info(p, c));
                return;
            case "list": list(p); return;
            case "add": case "remove":
                need(rest);
                rg.with(p, rest.length > 1 ? rest[1] : null, true, c -> rg.change(p, c, rest[0], false, word.equals("add")));
                return;
            case "addowner": case "removeowner":
                need(rest);
                rg.with(p, rest.length > 1 ? rest[1] : null, true, c -> rg.change(p, c, rest[0], true, word.equals("addowner")));
                return;
            case "upgrade":
                rg.with(p, null, true, c -> claims.strength.open(p, c));
                return;
            case "merge":
                rg.with(p, null, true, c -> {
                    if (c.block == null) {
                        tell(p, "claims.merge-no-block");
                        return;
                    }
                    List<Claim> added = claims.merge(p, c);
                    if (added.isEmpty()) {
                        tell(p, "claims.merge-none");
                    } else {
                        List<String> names = new ArrayList<>();
                        added.forEach(x -> names.add(x.name));
                        tell(p, "claims.merged", "group", c.group, "claims", String.join(", ", names), "count", String.valueOf(claims.group(c).size()));
                    }
                });
                return;
            case "unmerge":
                rg.with(p, null, true, c -> {
                    String g = c.group;
                    tell(p, claims.unmerge(c) ? "claims.unmerged" : "claims.unmerge-none", "claim", c.name, "group", g == null ? "" : g);
                });
                return;
            case "unhide":
                rg.with(p, null, true, c -> repairMenu(p, c));
                return;
            default:
                rg.run(s, a);
        }
    }

    private static void need(String[] a) {
        if (a.length < 1) {
            throw new me.tearsmilk.startyfy.command.Commands.Usage();
        }
    }

    /** The claim where he stands, in the look of the owner's reference: a header in the middle, labels and values. */
    void info(CommandSender to, Claim c) {
        Messages m = plugin.messages();
        String header = Messages.format(null, m.raw("claims.ps.info-header", "Информация о привате"));
        to.sendMessage(widths == null ? header : widths.centre(header, CHAT));
        String[] values = claims.values(c);
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i].equals("members") && c.members().isEmpty()) {
                values[i + 1] = m.raw("claims.ps.none", "(нет)");
            }
        }
        for (String line : m.rawList("claims.ps.info")) {
            to.sendMessage(Messages.format(null, line, values));
        }
    }

    // ---------------------------------------------------------------- mending a claim block: /ps unhide

    /** A small window: the block, what it needs, and the button that uses one block of the same tier from the inventory. */
    void repairMenu(Player p, Claim c) {
        PrivateBlocks.Kind k = c.block == null ? null : claims.blocks.kind(c.kind);
        if (k == null || k.durability <= 0 || !claims.repairTiers.contains(k.id)) {
            tell(p, "claims.repair-not-here");
            return;
        }
        if (c.wear <= 0) {
            tell(p, "claims.repair-full", "left", String.valueOf(claims.blocks.shownLeft(c)), "max", String.valueOf(claims.blocks.max(c)));
            return;
        }
        me.tearsmilk.startyfy.gui.Menu menu = plugin.icons().menu(p, "claim-repair", 3, "claim", c.name);
        String[] values = ClaimsModule.with(claims.values(c), "tier", claims.blockName(c), "have", String.valueOf(count(p, k.id)));
        menu.put(11, plugin.icons().text(me.tearsmilk.startyfy.gui.Icons.look(k.look, k.block), p, "claim-repair", "block", values), null);
        menu.put(13, plugin.icons().text(me.tearsmilk.startyfy.gui.Icons.look(k.look, k.block), p, "claim-repair", "need", values), null);
        menu.put(15, plugin.icons().button(p, "claim-repair", "mend", org.bukkit.Material.ANVIL, values), (pl, type) -> {
            repair(pl, c);
            Claim again = claims.index().byName(c.name);
            if (again == c && c.wear > 0) {
                repairMenu(pl, c);
            } else {
                pl.closeInventory();
            }
        });
        plugin.menus().open(p, menu);
    }

    private int count(Player p, String tier) {
        int n = 0;
        for (org.bukkit.inventory.ItemStack i : p.getInventory().getStorageContents()) {
            if (tier.equals(claims.blocks.kindOf(i)) && claims.blocks.plainItem(i)) {
                n += i.getAmount();
            }
        }
        return n;
    }

    /**
     * +1 durability for one real claim block of the same tier. The mending is on the disk before the block leaves the
     * inventory, so a crash can only leave him the block, never take it for nothing. On the thread of the player.
     */
    void repair(Player p, Claim c) {
        PrivateBlocks.Kind k = c.block == null ? null : claims.blocks.kind(c.kind);
        if (claims.index().byName(c.name) != c || k == null || !claims.repairTiers.contains(k.id) || !rg.manages(p, c)) {
            tell(p, "claims.repair-not-here");
            return;
        }
        org.bukkit.inventory.ItemStack[] all = p.getInventory().getStorageContents();
        int slot = -1;
        for (int i = 0; i < all.length; i++) {
            if (k.id.equals(claims.blocks.kindOf(all[i])) && claims.blocks.plainItem(all[i])) { // never one with bought durability
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            tell(p, "claims.repair-no-block", "tier", claims.blockName(c));
            return;
        }
        org.bukkit.inventory.ItemStack used = all[slot].clone();
        synchronized (claims) {
            if (claims.index().byName(c.name) != c) {
                return;
            }
            if (c.wear <= 0) {
                tell(p, "claims.repair-full", "left", String.valueOf(claims.blocks.max(c)), "max", String.valueOf(claims.blocks.max(c)));
                return;
            }
            c.wear--;
        }
        if (!claims.writeNow()) {
            synchronized (claims) {
                c.wear++;
            }
            tell(p, "command.error");
            return;
        }
        org.bukkit.inventory.ItemStack now = p.getInventory().getItem(slot);
        if (now == null || !now.isSimilar(used) || now.getAmount() != used.getAmount()) { // it went somewhere in the meantime
            synchronized (claims) {
                c.wear++;
            }
            claims.save();
            tell(p, "claims.repair-no-block", "tier", claims.blockName(c));
            return;
        }
        if (now.getAmount() <= 1) {
            p.getInventory().setItem(slot, null);
        } else {
            now.setAmount(now.getAmount() - 1);
            p.getInventory().setItem(slot, now);
        }
        tell(p, "claims.repaired", "claim", c.name, "left", String.valueOf(claims.blocks.shownLeft(c)), "max", String.valueOf(claims.blocks.max(c)));
    }

    /** The header in the middle, then a line per command: hover explains it, a click writes it into the chat. */
    void help(CommandSender s) {
        Messages m = plugin.messages();
        String header = Messages.format(null, m.raw("claims.ps.header", "Приваты"));
        s.sendMessage(widths == null ? header : widths.centre(header, CHAT));
        String hint = m.raw("claims.ps.hint", "");
        if (!hint.isEmpty()) {
            s.sendMessage(Messages.format(null, hint));
        }
        String label = "/" + "ps";
        for (String w : HELP) {
            String usage = m.raw("claims.ps.help." + w + ".usage", w);
            String line = Messages.format(null, m.raw("claims.ps.line", "&#7FE3F0{command}").replace("{command}", label + " " + usage));
            String about = Messages.format(null, String.join("\n", m.rawList("claims.ps.help." + w + ".hover")));
            if (s instanceof Player) {
                Clicks.send((Player) s, Clicks.part(line, "?" + label + " " + w + " ", about));
            } else {
                s.sendMessage(line + Messages.format(null, " &7- ") + about.replace("\n", " "));
            }
        }
        String footer = m.raw("claims.ps.footer", "");
        if (!footer.isEmpty()) {
            s.sendMessage(Messages.format(null, footer));
        }
    }

    /** His claims with where they are; a line leads home only where /ps home would. */
    private void list(Player p) {
        List<Claim> all = claims.of(p.getUniqueId(), false);
        Messages m = plugin.messages();
        if (all.isEmpty()) {
            tell(p, "claims.ps.list-none");
            return;
        }
        tell(p, "claims.ps.list-title", "count", String.valueOf(all.size()));
        for (Claim c : all) {
            int[] at = c.block != null ? c.block : new int[] {(c.box.x1 + c.box.x2) / 2, (c.box.y1 + c.box.y2) / 2, (c.box.z1 + c.box.z2) / 2};
            String role = m.raw("claims.role." + (c.owns(p.getUniqueId()) ? "owner" : "member"), "");
            String[] values = {"claim", c.name, "world", c.world, "x", String.valueOf(at[0]), "y", String.valueOf(at[1]), "z", String.valueOf(at[2]),
                    "block", claims.blockName(c), "role", role};
            String line = Messages.format(null, m.raw("claims.ps.list-line", "{claim}"), values);
            boolean home = c.home != null && (c.has(p.getUniqueId()) || p.hasPermission(ClaimsModule.ADMIN));
            String hover = Messages.format(null, m.raw(home ? "claims.ps.list-home" : "claims.ps.list-no-home", ""), values);
            List<BaseComponent> parts = new ArrayList<>();
            parts.add(Clicks.part(line, home ? "/ps home " + c.name : null, hover));
            Clicks.send(p, parts.toArray(new BaseComponent[0]));
        }
    }

    private Collection<String> words(CommandSender s, String[] a) {
        if (a.length == 1) {
            List<String> out = new ArrayList<>(HELP);
            for (String w : rg.words(s, a)) {
                if (!out.contains(w)) {
                    out.add(w);
                }
            }
            return out;
        }
        String w = a[0].toLowerCase(Locale.ROOT);
        if (Arrays.asList("add", "remove", "addowner", "removeowner").contains(w)) {
            if (a.length == 2) {
                return null;
            }
            List<String> mine = new ArrayList<>();
            if (s instanceof Player) {
                claims.of(((Player) s).getUniqueId(), true).forEach(c -> mine.add(c.name));
            }
            return mine;
        }
        return rg.words(s, a);
    }
}
