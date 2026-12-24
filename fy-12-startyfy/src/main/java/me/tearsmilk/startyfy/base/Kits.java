package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.gui.Pages;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.ItemCodec;
import me.tearsmilk.startyfy.util.Items;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Times;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.stream.Collectors;

/** /kit: written by hand in modules/base.yml or made from an inventory (data/kits.yml). */
final class Kits {

    static final class Kit {
        final String id;
        final String title;
        final String icon;
        /** "BREAD 8" or a coded item */
        final List<String> items;
        final boolean permission;
        final double price;
        /** seconds, -1 = once */
        final long cooldown;

        Kit(String id, String title, String icon, List<String> items, boolean permission, double price, long cooldown) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.items = items;
            this.permission = permission;
            this.price = price;
            this.cooldown = cooldown;
        }
    }

    private final StartyFyPlugin plugin;
    private final BaseModule base;
    private final DataFile file;
    private final Map<String, Kit> made = new ConcurrentSkipListMap<>();
    private volatile Map<String, Kit> written = Collections.emptyMap();

    Kits(StartyFyPlugin plugin, BaseModule base) {
        this.plugin = plugin;
        this.base = base;
        file = new DataFile(plugin, "kits", () -> {
            YamlConfiguration y = new YamlConfiguration();
            made.forEach((id, k) -> {
                y.set(id + ".title", k.title);
                y.set(id + ".icon", k.icon);
                y.set(id + ".items", k.items);
                y.set(id + ".permission", k.permission);
                y.set(id + ".price", k.price);
                y.set(id + ".cooldown", k.cooldown < 0 ? "once" : String.valueOf(k.cooldown));
            });
            return y;
        });
        made.putAll(read(file.read()));
    }

    void load(ConfigurationSection s) {
        written = s == null ? Collections.emptyMap() : read(s);
    }

    private static Map<String, Kit> read(ConfigurationSection all) {
        Map<String, Kit> out = new TreeMap<>();
        for (String id : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s != null) {
                String c = s.getString("cooldown", "0");
                out.put(id.toLowerCase(Locale.ROOT), new Kit(id.toLowerCase(Locale.ROOT), s.getString("title", id), s.getString("icon", "CHEST"),
                        new ArrayList<>(s.getStringList("items")), s.getBoolean("permission", false), s.getDouble("price", 0),
                        c.equals("once") ? -1 : Math.max(0, Times.parse(c))));
            }
        }
        return out;
    }

    private Kit get(String id) {
        Kit k = made.get(id.toLowerCase(Locale.ROOT));
        return k != null ? k : written.get(id.toLowerCase(Locale.ROOT));
    }

    private List<Kit> all() {
        Map<String, Kit> out = new TreeMap<>(written);
        out.putAll(made);
        return new ArrayList<>(out.values());
    }

    private static boolean may(CommandSender s, Kit k) {
        return !k.permission || s.hasPermission("startyfy.kits." + k.id) || s.hasPermission("startyfy.kits.*");
    }

    Collection<String> words(CommandSender s, String[] args) {
        if (args.length == 1) {
            List<String> out = all().stream().filter(k -> may(s, k)).map(k -> k.id).collect(Collectors.toList());
            if (s.hasPermission("startyfy.kit.admin")) {
                out.addAll(Arrays.asList("create", "delete"));
            }
            return out;
        }
        return args.length == 2 && s.hasPermission("startyfy.kit.admin") ? args[0].equalsIgnoreCase("delete") ? made.keySet() : null : Collections.emptyList();
    }

    static ItemStack item(String line) {
        if (line.startsWith("nbt:") || line.startsWith("bukkit:")) {
            return ItemCodec.read(line);
        }
        String[] w = line.trim().split("\\s+");
        int amount = 1;
        StringBuilder rest = new StringBuilder(w[0]);
        for (int i = 1; i < w.length; i++) {
            if (w[i].matches("\\d{1,4}")) {
                amount = Integer.parseInt(w[i]);
            } else {
                rest.append(' ').append(w[i]);
            }
        }
        ItemStack item = Items.parse(rest.toString());
        if (item != null) {
            item.setAmount(Math.max(1, amount));
        }
        return item;
    }

    /** On the thread of the player. Everything or nothing: without room for all of it nothing is given. */
    boolean give(Player p, Kit k, boolean force) {
        List<ItemStack> items = new ArrayList<>();
        for (String line : k.items) {
            ItemStack i = item(line);
            if (i == null) {
                plugin.getLogger().warning("Kit " + k.id + ": this server does not know \"" + (line.length() > 40 ? line.substring(0, 40) + "..." : line) + "\"");
                continue;
            }
            for (int left = i.getAmount(); left > 0; left -= i.getMaxStackSize()) {
                ItemStack part = i.clone();
                part.setAmount(Math.min(left, Math.max(1, i.getMaxStackSize())));
                items.add(part);
            }
        }
        int free = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) {
            free += i == null || i.getType() == Material.AIR ? 1 : 0;
        }
        if (!force && free < items.size()) {
            plugin.messages().send(p, "kit.no-room", "slots", String.valueOf(items.size()));
            return false;
        }
        items.forEach(i -> Items.give(p, i));
        return true;
    }

    void command(CommandSender s, String[] args) {
        boolean admin = s.hasPermission("startyfy.kit.admin");
        if (args.length == 0) {
            if (!(s instanceof Player)) {
                throw new Commands.Usage();
            }
            menu((Player) s, 0);
            return;
        }
        if (admin && args[0].equalsIgnoreCase("create") && args.length > 1 && s instanceof Player) {
            create((Player) s, args);
            return;
        }
        if (admin && args[0].equalsIgnoreCase("delete") && args.length > 1) {
            Kit k = made.remove(args[1].toLowerCase(Locale.ROOT));
            if (k != null) {
                file.save();
            }
            plugin.messages().send(s, k != null ? "kit.deleted" : written.containsKey(args[1].toLowerCase(Locale.ROOT)) ? "kit.in-file" : "kit.none", "kit", Messages.literal(args[1]));
            return;
        }
        Kit k = get(args[0]);
        if (k == null || !may(s, k)) {
            plugin.messages().send(s, "kit.none", "kit", Messages.literal(args[0]));
        } else if (admin && args.length > 1) {
            Player p = base.online(s, args[1]);
            if (p != null) {
                plugin.sched().with(p, () -> {
                    give(p, k, true);
                    plugin.messages().send(p, "kit.got", "kit", k.title);
                });
                plugin.messages().send(s, "kit.given", "kit", k.title, "player", p.getName());
            }
        } else if (s instanceof Player) {
            take((Player) s, k);
        } else {
            throw new Commands.Usage();
        }
    }

    private void take(Player p, Kit k) {
        boolean free = p.hasPermission("startyfy.kits.free");
        String key = "kit-" + k.id;
        long left = free ? 0 : base.cooldowns().left(p.getUniqueId(), key);
        if (left > 0) {
            plugin.messages().send(p, k.cooldown < 0 ? "kit.once" : "base.cooldown", "time", plugin.messages().time(left));
            return;
        }
        double price = free ? 0 : k.price;
        if (!base.money().take(p, price)) {
            plugin.messages().send(p, "money.not-enough", "sum", base.money().show(Math.max(0, price - base.money().balance(p))));
            return;
        }
        if (!free && !base.cooldowns().start(p.getUniqueId(), key, k.cooldown < 0 ? Long.MAX_VALUE : k.cooldown)) {
            base.money().giveBack(p, price);
            return;
        }
        if (!give(p, k, false)) {
            base.money().giveBack(p, price);
            base.cooldowns().clear(p.getUniqueId(), key);
            return;
        }
        plugin.messages().send(p, "kit.got", "kit", k.title);
    }

    /** /kit create NAME [cooldown|once] [price]: what the admin carries. */
    private void create(Player p, String[] args) {
        String id = args[1].toLowerCase(Locale.ROOT);
        long cooldown = args.length > 2 ? args[2].equalsIgnoreCase("once") ? -1 : Times.parse(args[2]) : 86400;
        double price = args.length > 3 ? args[3].equals("0") ? 0 : Money.parse(args[3]) : 0;
        if (!id.matches("[\\p{L}\\p{N}_-]{1,24}") || price < 0 || args.length > 2 && cooldown < 0 && !args[2].equalsIgnoreCase("once")) {
            throw new Commands.Usage();
        }
        List<String> items = new ArrayList<>();
        for (ItemStack i : p.getInventory().getContents()) {
            if (i != null && i.getType() != Material.AIR) {
                items.add(ItemCodec.write(i));
            }
        }
        if (items.isEmpty()) {
            plugin.messages().send(p, "kit.empty-hands");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        made.put(id, new Kit(id, args[1], hand.getType() == Material.AIR ? "CHEST" : hand.getType().name(), items, false, price, cooldown));
        file.save();
        plugin.messages().send(p, "kit.created", "kit", id, "count", String.valueOf(items.size()));
    }

    /** The kit a new player gets, without a pause for the next one. */
    void first(Player p, String id) {
        Kit k = id == null || id.isEmpty() ? null : get(id);
        if (k != null && base.cooldowns().start(p.getUniqueId(), "kit-" + k.id, k.cooldown < 0 ? Long.MAX_VALUE : k.cooldown)) {
            give(p, k, true);
        }
    }

    private void menu(Player p, int page) {
        List<Kit> list = all().stream().filter(k -> may(p, k)).collect(Collectors.toList());
        if (list.isEmpty()) {
            plugin.messages().send(p, "kit.empty");
            return;
        }
        Icons icons = plugin.icons();
        Pages pages = new Pages(plugin, p, "kits", list.size(), page);
        for (int i = 0; i < pages.here(); i++) {
            Kit k = list.get(pages.from() + i);
            long left = base.cooldowns().left(p.getUniqueId(), "kit-" + k.id);
            String state = left > 0 ? k.cooldown < 0 ? "taken" : "wait" : "ready";
            pages.menu.put(pages.slot(i), icons.text(Icons.look(k.icon, Material.CHEST), p, "kits", "kit", "kit", k.title,
                    "price", k.price > 0 ? plugin.messages().raw("gui.warps.price", "{price}").replace("{price}", base.money().show(k.price)) : "",
                    "state", plugin.messages().raw("gui.kits." + state, "").replace("{time}", plugin.messages().time(left)),
                    "again", k.cooldown > 0 ? plugin.messages().raw("gui.kits.again", "").replace("{time}", plugin.messages().time(k.cooldown)) : ""), (pl, click) -> {
                if (click.isRightClick()) {
                    look(pl, k, page, 0);
                } else {
                    take(pl, k);
                    menu(pl, page);
                }
            });
        }
        pages.open(next -> menu(p, next));
    }

    /** What is inside. */
    private void look(Player p, Kit k, int page, int part) {
        List<ItemStack> items = k.items.stream().map(Kits::item).filter(java.util.Objects::nonNull).collect(Collectors.toList());
        Pages pages = new Pages(plugin, p, "kit-inside", items.size(), part, "kit", k.title);
        for (int i = 0; i < pages.here(); i++) {
            pages.menu.put(pages.slot(i), items.get(pages.from() + i), null);
        }
        pages.menu.put(pages.menu.size() - 5, plugin.icons().button(p, "common", "back", Material.ARROW), (pl, c) -> menu(pl, page));
        pages.open(next -> look(p, k, page, next));
    }
}
