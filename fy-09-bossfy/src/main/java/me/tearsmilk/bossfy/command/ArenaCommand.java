package me.tearsmilk.bossfy.command;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.arena.ArenaRegistry;
import me.tearsmilk.bossfy.arena.Builder;
import me.tearsmilk.bossfy.arena.Cuboid;
import me.tearsmilk.bossfy.arena.Spot;
import me.tearsmilk.bossfy.arena.Style;
import me.tearsmilk.bossfy.listener.WandListener;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /boss arena ... */
final class ArenaCommand extends Sub {

    private static final List<String> WORDS = Arrays.asList("wand", "pos1", "pos2", "create", "build", "boss", "entry", "clearentries",
            "exit", "pvp", "bosses", "enable", "disable", "list", "info", "tp", "remove");

    private final BossFyPlugin plugin;

    ArenaCommand(BossFyPlugin plugin) {
        super("arena", "bossfy.admin");
        this.plugin = plugin;
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return WORDS;
        }
        List<String> out = new ArrayList<>();
        String word = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && !Arrays.asList("wand", "pos1", "pos2", "create", "build", "list").contains(word)) {
            plugin.arenas().all().forEach(a -> out.add(a.id));
        } else if (args.length == 3 && word.equals("build")) {
            out.addAll(Style.ids());
            out.add("random");
        } else if (args.length == 3 && word.equals("pvp")) {
            out.addAll(Arrays.asList("allow", "deny", "default"));
        } else if (args.length >= 3 && word.equals("bosses")) {
            out.add("all");
            plugin.bosses().all().forEach(b -> out.add(b.id));
        }
        return out;
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    @Override
    public void run(CommandSender sender, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String id = args.length < 2 ? null : args[1].toLowerCase(Locale.ROOT);
        if (!WORDS.contains(word)) {
            help(sender);
            return;
        }
        Player p = sender instanceof Player ? (Player) sender : null;
        if (p == null && !Arrays.asList("list", "info", "remove", "enable", "disable", "pvp", "bosses", "clearentries").contains(word)) {
            say(sender, "command.players-only");
            return;
        }
        switch (word) {
            case "wand":
                Items.give(p, plugin.wand().wand());
                say(p, "wand.given");
                return;
            case "pos1":
            case "pos2":
                plugin.wand().corner(p, word.equals("pos1"), p.getLocation().getBlock());
                return;
            case "list":
                say(sender, "arena.list", "count", String.valueOf(plugin.arenas().all().size()));
                plugin.arenas().all().forEach(a -> line(sender, a));
                return;
            default:
        }
        if (id == null) {
            help(sender);
            return;
        }
        if (word.equals("create") || word.equals("build")) {
            if (!id.matches("[a-z0-9_-]{1,32}")) {
                say(p, "arena.bad-id");
            } else if (plugin.arenas().get(id) != null) {
                say(p, "arena.exists", "id", id);
            } else if (word.equals("create")) {
                create(p, id);
            } else {
                build(p, id, args.length < 3 ? Style.CLASSIC.id() : args[2]);
            }
            return;
        }
        Arena a = plugin.arenas().get(id);
        if (a == null) {
            say(sender, "command.no-arena", "id", id);
            return;
        }
        if (a.working() && !word.equals("info") && !word.equals("tp")) {
            say(sender, "arena.working", "id", id);
            return;
        }
        edit(sender, p, a, word, args);
    }

    private void line(CommandSender to, Arena a) {
        String look = a.style() == null ? "" : plugin.messages().raw("arena.line-style", "").replace("{style}", name(a.style()));
        to.sendMessage(Messages.format(null, plugin.messages().raw("arena.line", "{id}") + look, "id", a.id, "world", a.world,
                "size", (a.box.maxX - a.box.minX + 1) + "x" + (a.box.maxY - a.box.minY + 1) + "x" + (a.box.maxZ - a.box.minZ + 1),
                "entries", String.valueOf(a.entries().size()), "state", plugin.messages().plain("arena.state-"
                        + (a.working() ? "working" : !a.enabled() ? "disabled" : a.world() == null ? "no-world" : plugin.fights().in(a.id) != null ? "fight" : "free"))));
    }

    private void create(Player p, String id) {
        WandListener.Selection s = plugin.wand().selection(p);
        Cuboid box = s == null ? null : s.box();
        if (box == null) {
            say(p, "arena.no-selection");
            return;
        }
        int max = plugin.getConfig().getInt("arena.max-size");
        int wide = Math.max(box.maxX - box.minX, box.maxZ - box.minZ) + 1;
        if (wide > max || Math.min(box.maxX - box.minX, box.maxZ - box.minZ) + 1 < 9 || box.maxY - box.minY + 1 < 4) {
            say(p, "arena.bad-size", "max", String.valueOf(max));
            return;
        }
        Arena other = plugin.arenas().overlapping(s.world, box);
        if (other != null) {
            say(p, "arena.overlaps", "id", other.id);
            return;
        }
        Arena a = new Arena(id, s.world, box, false);
        if (a.contains(p)) { // the usual case: the admin stands in the middle
            ArenaRegistry.boss(a, Spot.of(p.getLocation()));
        }
        plugin.arenas().add(a);
        WandListener.outline(p, box, s.world);
        say(p, a.contains(p) ? "arena.created" : "arena.created-no-boss", "id", id);
    }

    private String name(Style style) {
        return plugin.messages().raw("arena.style-" + style.id(), style.id());
    }

    private void help(CommandSender to) {
        plugin.messages().sendList(to, "arena.help");
        plugin.messages().sendList(to, "arena.help-styles");
    }

    private void build(Player p, String id, String look) {
        Style style = Style.of(look);
        if (style == null) {
            say(p, "arena.bad-style", "style", look, "styles", String.join(", ", Style.ids()) + ", random");
            return;
        }
        Location at = p.getLocation().getBlock().getLocation();
        Cuboid box = Builder.box(at);
        Arena other = plugin.arenas().overlapping(at.getWorld().getName(), box);
        if (other != null) {
            say(p, "arena.overlaps", "id", other.id);
            return;
        }
        say(p, "arena.building", "id", id);
        plugin.builder().build(id, at, style, key -> say(p, key, "id", id));
    }

    private void edit(CommandSender sender, Player p, Arena a, String word, String[] args) {
        switch (word) {
            case "boss":
                if (!a.contains(p)) {
                    say(p, "arena.not-inside");
                    return;
                }
                plugin.arenas().change(a, x -> ArenaRegistry.boss(x, Spot.of(p.getLocation())));
                break;
            case "entry": {
                if (!a.world.equals(p.getWorld().getName())) {
                    say(p, "arena.not-inside");
                    return;
                }
                List<Spot> spots = new ArrayList<>(a.entries());
                spots.add(Spot.of(p.getLocation()));
                plugin.arenas().change(a, x -> ArenaRegistry.entries(x, spots));
                say(p, "arena.entry", "id", a.id, "count", String.valueOf(spots.size()));
                return;
            }
            case "clearentries":
                plugin.arenas().change(a, x -> ArenaRegistry.entries(x, new ArrayList<>()));
                break;
            case "exit":
                if (a.contains(p)) {
                    say(p, "arena.exit-inside", "id", a.id);
                    return;
                }
                plugin.arenas().change(a, x -> ArenaRegistry.exit(x, p.getLocation()));
                break;
            case "pvp": {
                String v = args.length < 3 ? "" : args[2].toLowerCase(Locale.ROOT);
                if (!Arrays.asList("allow", "deny", "default").contains(v)) {
                    help(sender);
                    return;
                }
                plugin.arenas().change(a, x -> ArenaRegistry.pvp(x, v.equals("default") ? null : (Boolean) v.equals("allow")));
                break;
            }
            case "bosses": {
                List<String> ids = new ArrayList<>();
                for (int i = 2; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("all")) {
                        ids.clear();
                        break;
                    }
                    if (plugin.bosses().get(args[i]) == null) {
                        say(sender, "command.no-boss", "id", args[i]);
                        return;
                    }
                    ids.add(args[i].toLowerCase(Locale.ROOT));
                }
                plugin.arenas().change(a, x -> ArenaRegistry.bosses(x, ids));
                break;
            }
            case "enable":
            case "disable":
                plugin.arenas().change(a, x -> ArenaRegistry.enabled(x, word.equals("enable")));
                break;
            case "info":
                line(sender, a);
                if (p != null) {
                    WandListener.outline(p, a.box, a.world);
                }
                return;
            case "tp": {
                Location to = a.bossSpot() != null ? a.bossSpot() : a.world() == null ? null : a.center();
                if (to == null) {
                    say(p, "arena.no-world");
                } else {
                    Compat.teleport(p, to);
                }
                return;
            }
            default:
                remove(sender, a);
                return;
        }
        say(sender, "arena.changed", "id", a.id);
    }

    private void remove(CommandSender sender, Arena a) {
        if (plugin.fights().in(a.id) != null) {
            say(sender, "arena.has-fight", "id", a.id);
        } else if (a.built) {
            say(sender, "arena.removing", "id", a.id);
            plugin.builder().remove(a, () -> say(sender, "arena.removed", "id", a.id));
        } else {
            plugin.arenas().remove(a);
            say(sender, "arena.removed", "id", a.id);
        }
    }
}
