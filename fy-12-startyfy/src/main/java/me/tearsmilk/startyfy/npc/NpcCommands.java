package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** /npc */
final class NpcCommands {

    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");
    private static final List<String> WORDS = Arrays.asList("menu", "create", "edit", "delete", "list", "here", "tp", "copy", "type", "skin", "text", "gear", "click",
            "look", "cooldown", "price", "permission");
    private static final List<String> SLOTS = Arrays.asList("hand", "off_hand", "head", "chest", "legs", "feet", "clear");

    private final NpcModule npcs;
    private final StartyFyPlugin plugin;
    private final NpcMenu menu;

    NpcCommands(NpcModule npcs, StartyFyPlugin plugin) {
        this.npcs = npcs;
        this.plugin = plugin;
        this.menu = new NpcMenu(npcs, plugin, this);
    }

    void register() {
        npcs.cmd("npc").player(this::run).complete(this::words);
    }

    private void tell(Player p, String key, String... values) {
        plugin.messages().send(p, key, values);
    }

    static List<String> types() {
        List<String> out = new ArrayList<>();
        out.add(Npc.PLAYER);
        for (EntityType t : EntityType.values()) {
            if (t.isAlive() && t.isSpawnable() && t != EntityType.PLAYER && !t.name().equals("MANNEQUIN") && !t.name().equals("ENDER_DRAGON")
                    && t.getEntityClass() != null && LivingEntity.class.isAssignableFrom(t.getEntityClass())) {
                out.add(t.name());
            }
        }
        return out;
    }

    private void run(Player p, String[] a) {
        String word = a.length == 0 ? "menu" : a[0].toLowerCase(Locale.ROOT);
        if (word.equals("menu")) {
            menu.list(p, 0);
            return;
        }
        if (word.equals("list")) {
            tell(p, "npc.list", "names", npcs.names().isEmpty() ? "-" : String.join(", ", npcs.names()));
            return;
        }
        if (a.length < 2 || !WORDS.contains(word)) {
            throw new Commands.Usage();
        }
        if (word.equals("create")) {
            create(p, a[1], a.length > 2 ? a[2] : Npc.PLAYER);
            return;
        }
        Npc n = npcs.get(a[1]);
        if (n == null) {
            tell(p, "npc.unknown", "name", Messages.literal(a[1]));
            return;
        }
        String rest = a.length > 2 ? String.join(" ", Arrays.copyOfRange(a, 2, a.length)) : "";
        switch (word) {
            case "edit": menu.edit(p, n); return;
            case "delete": npcs.remove(n); tell(p, "npc.deleted", "name", n.name); return;
            case "tp": {
                Location l = n.place();
                if (l == null) {
                    tell(p, "npc.no-world");
                } else {
                    Compat.teleport(p, l);
                }
                return;
            }
            case "here": n.move(p.getLocation()); break;
            case "copy":
                if (free(p, need(a, 2))) {
                    npcs.add(n.copy(a[2], p.getLocation()));
                    tell(p, "npc.created", "name", a[2]);
                }
                return;
            case "type":
                if (!type(p, n, need(a, 2))) {
                    return;
                }
                break;
            case "skin": skin(p, n, need(a, 2)); return;
            case "text":
                need(a, 2);
                n.lines = rest.equalsIgnoreCase("clear") ? Collections.emptyList() : Arrays.asList(rest.split("\\|", 20));
                break;
            case "gear":
                if (!gear(p, n, need(a, 2).toLowerCase(Locale.ROOT))) {
                    return;
                }
                break;
            case "click": {
                need(a, 2);
                List<String> c = new ArrayList<>(n.clicks);
                if (rest.equalsIgnoreCase("clear")) {
                    c.clear();
                } else {
                    c.add(rest);
                }
                n.clicks = c;
                break;
            }
            case "look": n.looks = !n.looks; break;
            case "cooldown": {
                long s = me.tearsmilk.startyfy.util.Times.parse(need(a, 2));
                try {
                    s = s >= 0 ? s : Long.parseLong(a[2]);
                } catch (NumberFormatException e) {
                    throw new Commands.Usage();
                }
                n.cooldown = (int) Math.max(0, Math.min(s, 31_536_000));
                break;
            }
            case "price":
                try {
                    double d = Double.parseDouble(need(a, 2).replace(',', '.'));
                    if (!(d >= 0 && d < 1e15)) {
                        throw new Commands.Usage();
                    }
                    n.price = d;
                } catch (NumberFormatException e) {
                    throw new Commands.Usage();
                }
                break;
            default: n.permission = need(a, 2).equalsIgnoreCase("none") ? "" : a[2];
        }
        done(p, n);
    }

    private static String need(String[] a, int i) {
        if (a.length <= i) {
            throw new Commands.Usage();
        }
        return a[i];
    }

    void done(Player p, Npc n) {
        n.version++;
        npcs.add(n);
        tell(p, "npc.changed", "name", n.name);
    }

    private boolean free(Player p, String name) {
        if (!NAME.matcher(name).matches()) {
            tell(p, "npc.bad-name");
        } else if (npcs.get(name) != null) {
            tell(p, "npc.exists", "name", name);
        } else {
            return true;
        }
        return false;
    }

    boolean create(Player p, String name, String type) {
        if (!free(p, name)) {
            return false;
        }
        Npc n = new Npc(name);
        n.move(p.getLocation());
        if (!type(p, n, type)) {
            return false;
        }
        n.lines = Collections.singletonList("&e" + name);
        npcs.add(n);
        tell(p, "npc.created", "name", name);
        return true;
    }

    boolean type(Player p, Npc n, String type) {
        String t = type.toUpperCase(Locale.ROOT);
        EntityType e = Compat.entity(t);
        String real = t.equals(Npc.PLAYER) || e == null ? t : e.name();
        if (!types().contains(real)) {
            tell(p, "npc.no-type", "type", Messages.literal(type));
            return false;
        }
        n.type = real;
        return true;
    }

    /** By the name of a licensed account; "me" = what the player wears now. */
    void skin(Player p, Npc n, String name) {
        java.util.function.Consumer<me.tearsmilk.startyfy.util.Skin> set = skin -> plugin.sched().entity(p, () -> {
            if (skin == null) {
                tell(p, "npc.no-skin", "name", Messages.literal(name));
            } else if (npcs.get(n.name) == n) {
                n.skin = skin;
                n.skinName = name;
                done(p, n);
            }
        });
        if (name.equalsIgnoreCase("me")) {
            set.accept(plugin.skins().of(p));
        } else {
            tell(p, "npc.looking");
            plugin.skins().find(name).whenComplete((skin, error) -> set.accept(error == null ? skin : null));
        }
    }

    boolean gear(Player p, Npc n, String slot) {
        if (slot.equals("clear")) {
            n.gear = Collections.emptyMap();
            return true;
        }
        if (!SLOTS.contains(slot)) {
            throw new Commands.Usage();
        }
        ItemStack item = p.getInventory().getItemInMainHand();
        if (item.getType() == Material.AIR) {
            n.gear(EquipmentSlot.valueOf(slot.toUpperCase(Locale.ROOT)), null);
        } else {
            ItemStack one = item.clone();
            one.setAmount(1);
            n.gear(EquipmentSlot.valueOf(slot.toUpperCase(Locale.ROOT)), one);
        }
        return true;
    }

    private Collection<String> words(CommandSender s, String[] a) {
        if (a.length == 1) {
            return WORDS;
        }
        if (a.length == 2) {
            return a[0].equalsIgnoreCase("create") ? Collections.emptyList() : npcs.names();
        }
        if (a.length > 3) {
            return Collections.emptyList();
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "create": case "type": return types();
            case "gear": return SLOTS;
            case "skin": return Collections.singletonList("me");
            case "click": return Arrays.asList("console:", "player:", "say:", "clear");
            case "cooldown": return Arrays.asList("0", "5s", "1h", "1d");
            default: return Collections.emptyList();
        }
    }
}
