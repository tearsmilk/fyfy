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
    static final List<String> HELP = Arrays.asList("info", "list", "add", "remove", "addowner", "removeowner", "flag", "home", "sethome", "show", "unhide", "upgrade");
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
                if (rest.length > 0) {
                    rg.run(s, a);
                } else {
                    rg.with(p, null, false, c -> claims.visits.info(p, c));
                }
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
            case "unhide": case "upgrade":
                tell(p, "claims.ps.soon", "command", word);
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
