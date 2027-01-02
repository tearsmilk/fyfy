package me.tearsmilk.startyfy.custom;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.economy.BuiltInEconomy;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.hook.Clans;
import me.tearsmilk.startyfy.hook.Credits;
import me.tearsmilk.startyfy.hook.Hooks;
import me.tearsmilk.startyfy.hook.Ranks;
import me.tearsmilk.startyfy.hook.Titles;
import me.tearsmilk.startyfy.hook.Yumi;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Menus the owner writes himself: one file per menu in custom-menus/, opened by their own commands, by /menu ID and from
 * other menus. Items show and react by conditions; a click runs actions in order. Nothing can be taken out of these
 * windows; prices go through the journals of their currencies and a book of purchases of their own.
 */
public final class CustomModule extends Module implements Listener {

    static final String FOLDER = "custom-menus";
    /** The examples written into a new folder. */
    private static final String[] EXAMPLES = {"main", "help", "donate", "donate-credits"};
    /** Words a command line of an action may have: nothing a player can choose himself. */
    private static final Set<String> SAFE = new HashSet<>(Arrays.asList("player", "name", "uuid", "world", "page", "menu"));

    enum How { FRESH, PUSH, KEEP }

    private static final class Place {
        final String id;
        final int page;

        Place(String id, int page) {
            this.id = id;
            this.page = page;
        }
    }

    private volatile Map<String, MenuSpec> menus = Collections.emptyMap();
    private final Map<String, Cmd> commands = new LinkedHashMap<>();
    private final Map<UUID, View> open = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Place>> history = new ConcurrentHashMap<>();
    private final Map<String, Optional<Skin>> skins = new ConcurrentHashMap<>();
    private volatile ClickGate gate = new ClickGate(150);
    private volatile String mainMenu = "main";
    /** The menu whose file asks for the word "menu": a bare /menu opens it. */
    private volatile String bareMenu;
    private volatile String plainColor = "&#555555";
    private volatile String denySound = "";
    private volatile String groupCommand = "yumi group give {player} {group} {time}";
    private volatile boolean refund = true;
    private Purchases purchases;
    private boolean started;

    public CustomModule(StartyFyPlugin plugin) {
        super(plugin, "custom");
    }

    // ---------------------------------------------------------------- start, stop, files

    @Override
    protected void reload(Problems problems) {
        gate = new ClickGate(conf().getLong("click-cooldown"));
        mainMenu = conf().getString("main-menu", "").trim().toLowerCase(Locale.ROOT);
        plainColor = conf().getString("title-color", "&#555555");
        denySound = conf().getString("deny-sound", "");
        groupCommand = conf().getString("group-command", groupCommand);
        String after = conf().getString("unfinished-purchases", "refund").trim().toLowerCase(Locale.ROOT);
        if (!after.equals("refund") && !after.equals("reward")) {
            problems.add("modules/custom.yml", "unfinished-purchases: refund or reward - " + after);
        }
        refund = !after.equals("reward");
        examples();
        load(problems);
        if (started) {
            register(problems);
            closeAll();
        }
    }

    @Override
    protected void enable() {
        started = true;
        try {
            purchases = new Purchases(new File(plugin.getDataFolder(), "data/menu-purchases.txt"));
        } catch (IOException e) {
            plugin.trouble("data/menu-purchases.txt cannot be read, menus take no prices until it can", e);
        }
        listen(this);
        command("menu").everyone().player(this::menuCommand).complete((s, a) -> a.length == 1 ? visible(s) : Collections.<String>emptyList());
        Problems problems = new Problems("en_en");
        register(problems);
        problems.list().forEach(p -> plugin.getLogger().warning(p));
        plugin.sched().globalLater(() -> settle(0), 100L); // the plugins of the currencies have started by then
    }

    @Override
    protected void disable() {
        started = false;
        for (Cmd c : commands.values()) {
            plugin.commands().remove(c);
        }
        commands.clear();
        closeAll();
        history.clear();
        if (purchases != null) {
            purchases.close();
            purchases = null;
        }
    }

    /** A new folder gets the examples; one the owner has emptied stays empty. */
    private void examples() {
        File folder = new File(plugin.getDataFolder(), FOLDER);
        if (!folder.exists()) {
            folder.mkdirs();
            for (String name : EXAMPLES) {
                plugin.saveMissing(FOLDER + "/" + name + ".yml");
            }
        }
    }

    /** Reads every file of custom-menus/. A file with a mistake YAML cannot read keeps its last good version. */
    private void load(Problems problems) {
        File[] files = new File(plugin.getDataFolder(), FOLDER).listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) {
            files = new File[0];
        }
        Arrays.sort(files);
        Map<String, MenuSpec> next = new LinkedHashMap<>();
        for (File f : files) {
            String where = FOLDER + "/" + f.getName();
            String id = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            if (!MenuSpec.ID.matcher(id).matches()) {
                problems.add(where, "the name of the file is the id of the menu: latin letters, digits, - and _");
                continue;
            }
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.load(f);
            } catch (IOException | InvalidConfigurationException e) {
                problems.add(where, (menus.containsKey(id) ? "the last good version stays: " : "") + e.getMessage());
                if (menus.containsKey(id)) {
                    next.put(id, menus.get(id));
                }
                continue;
            }
            next.put(id, MenuSpec.parse(id, y, m -> problems.add(where, m)));
        }
        for (MenuSpec m : next.values()) {
            List<List<Action>> all = new ArrayList<>();
            all.add(m.openActions);
            for (ItemSpec i : m.items) {
                all.addAll(i.clicks.values());
                if (i.otherwise != null) {
                    all.addAll(i.otherwise.clicks.values());
                }
            }
            for (List<Action> list : all) {
                for (Action a : list) {
                    if (a.type == Action.Type.MENU && !next.containsKey(a.arg)) {
                        problems.add(FOLDER + "/" + m.id + ".yml", "menu: there is no menu " + a.arg + " (custom-menus/" + a.arg + ".yml)");
                    }
                }
            }
        }
        if (!mainMenu.isEmpty() && !next.containsKey(mainMenu)) {
            problems.add("modules/custom.yml", "main-menu: there is no menu " + mainMenu);
        }
        for (String id : next.keySet()) {
            String node = "startyfy.menu." + id;
            if (Bukkit.getPluginManager().getPermission(node) == null) { // without it only operators would have it
                Bukkit.getPluginManager().addPermission(new Permission(node, PermissionDefault.TRUE));
            }
        }
        menus = Collections.unmodifiableMap(next);
        skins.clear();
    }

    /** The commands of the menus, again after every reading of the files. Global thread. */
    private void register(Problems problems) {
        for (Cmd c : commands.values()) {
            plugin.commands().remove(c);
        }
        commands.clear();
        bareMenu = null;
        Set<String> used = new HashSet<>();
        for (MenuSpec m : menus.values()) {
            String where = FOLDER + "/" + m.id + ".yml";
            List<String> words = new ArrayList<>();
            for (String w : m.commands) {
                Cmd other = plugin.commands().of(w);
                if (w.equals("menu")) {
                    bareMenu = m.id;
                } else if (w.equals(Brand.COMMAND) || w.equals(Brand.FIRST_ID) || w.equals("starty")) {
                    problems.add(where, "commands: /" + w + " is the command of the plugin itself");
                } else if (!used.add(w)) {
                    problems.add(where, "commands: /" + w + " belongs to another menu already");
                } else if (other != null && other.module != this && !m.override) {
                    problems.add(where, "commands: /" + w + " is a command of " + Brand.NAME + " (" + other.module.id + ") already; override: true takes it");
                } else {
                    words.add(w);
                }
            }
            if (words.isEmpty()) {
                continue;
            }
            String id = m.id;
            Cmd c = new Cmd(this, words.get(0), words.subList(1, words.size()).toArray(new String[0])).perm("startyfy.menu." + id).everyone()
                    .player((p, a) -> open(p, id, a.length > 0 && a[0].matches("\\d{1,3}") ? Integer.parseInt(a[0]) - 1 : 0, How.FRESH, false));
            if (m.override) {
                c.take();
            }
            plugin.commands().add(c);
            commands.put(id, c);
            for (String w : words) {
                if (!plugin.commands().holds(w)) {
                    plugin.getLogger().info(where + ": /" + w + " belongs to another plugin, this menu opens with /" + Brand.command(w) + " (override: true takes the word)");
                }
            }
        }
    }

    /** Every custom menu shut, for example because its file has changed. */
    private void closeAll() {
        for (View v : new ArrayList<>(open.values())) {
            open.remove(v.player.getUniqueId(), v);
            v.stop();
            Player p = v.player;
            if (plugin.isEnabled()) {
                plugin.sched().entity(p, () -> {
                    if (p.getOpenInventory().getTopInventory().getHolder() instanceof View) {
                        p.closeInventory();
                    }
                });
            } else {
                try {
                    p.closeInventory();
                } catch (RuntimeException e) {
                    // Folia during shutdown: the player is being disconnected anyway
                }
            }
        }
    }

    // ---------------------------------------------------------------- commands

    private void menuCommand(Player p, String[] args) {
        String id = args.length == 0 ? bareMenu != null ? bareMenu : mainMenu : args[0].toLowerCase(Locale.ROOT);
        if (id == null || id.isEmpty()) {
            throw new Commands.Usage();
        }
        int page = args.length > 1 && args[1].matches("\\d{1,3}") ? Integer.parseInt(args[1]) - 1 : 0;
        open(p, id, page, How.FRESH, false);
    }

    private Collection<String> visible(CommandSender s) {
        List<String> out = new ArrayList<>();
        for (MenuSpec m : menus.values()) {
            if (!(s instanceof Player) || may((Player) s, m)) {
                out.add(m.id);
            }
        }
        return out;
    }

    /** /starty menus reload | list | open ID [player]. The caller has checked startyfy.admin. */
    public void admin(CommandSender sender, String[] args) {
        String word = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if (word.equals("reload")) {
            plugin.sched().global(() -> {
                Problems problems = new Problems("en_en");
                load(problems);
                register(problems);
                closeAll();
                List<String> list = problems.list();
                list.forEach(p -> plugin.getLogger().warning(p));
                plugin.messages().send(sender, list.isEmpty() ? "custom.reloaded" : "custom.reloaded-problems", "count", String.valueOf(menus.size()), "problems", String.valueOf(list.size()));
                list.stream().limit(10).forEach(p -> sender.sendMessage(Messages.format(null, "&7- &f{text}", "text", Messages.literal(p))));
            });
        } else if (word.equals("list")) {
            if (menus.isEmpty()) {
                plugin.messages().send(sender, "custom.list-empty");
                return;
            }
            List<String> parts = new ArrayList<>();
            for (MenuSpec m : menus.values()) {
                Cmd c = commands.get(m.id);
                parts.add(m.id + (c != null ? " (/" + c.name + ")" : m.id.equals(bareMenu) || m.id.equals(mainMenu) && bareMenu == null ? " (/menu)" : ""));
            }
            plugin.messages().send(sender, "custom.list", "count", String.valueOf(menus.size()), "list", String.join(", ", parts));
        } else if (word.equals("open") && args.length > 2) {
            String id = args[2].toLowerCase(Locale.ROOT);
            Player target = args.length > 3 ? Bukkit.getPlayerExact(args[3]) : sender instanceof Player ? (Player) sender : null;
            if (target == null) {
                plugin.messages().send(sender, args.length > 3 ? "command.no-player" : "command.players-only", "player", args.length > 3 ? args[3] : "");
            } else if (!menus.containsKey(id)) {
                plugin.messages().send(sender, "custom.no-menu", "menu", id);
            } else {
                plugin.sched().entity(target, () -> open(target, id, 0, How.FRESH, true));
                plugin.messages().send(sender, "custom.opened", "menu", id, "player", target.getName());
            }
        } else {
            plugin.messages().send(sender, "command.usage", "usage", "/" + Brand.COMMAND + " menus <reload|list|open> [" + plugin.messages().raw("custom.menu-word", "menu") + "] [player]");
        }
    }

    /** For the tab completion of /starty menus open. */
    public Collection<String> ids() {
        return menus.keySet();
    }

    // ---------------------------------------------------------------- opening and drawing

    private boolean may(Player p, MenuSpec m) {
        return p.hasPermission("startyfy.menu." + m.id) && (m.permission.isEmpty() || p.hasPermission(m.permission));
    }

    /**
     * Opens a menu on the thread of the player, never inside an inventory event.
     * @param force without the permission check (an admin opened it, or the player is in it already)
     */
    boolean open(Player p, String id, int page, How how, boolean force) {
        MenuSpec m = menus.get(id);
        if (m == null) {
            plugin.messages().send(p, "custom.no-menu", "menu", id);
            return false;
        }
        if (!force && !may(p, m)) {
            deny(p, m.deny, "custom.no-permission", null);
            return false;
        }
        UUID u = p.getUniqueId();
        View old = open.get(u);
        if (how == How.PUSH && old != null) {
            Deque<Place> back = history.computeIfAbsent(u, k -> new ArrayDeque<>());
            back.push(new Place(old.spec.id, old.page));
            while (back.size() > 20) {
                back.removeLast();
            }
        } else if (how == How.FRESH) {
            history.remove(u);
        }
        View v = new View(m, p, Math.max(0, Math.min(page, m.pages - 1)));
        Who who = new Who(p, v);
        String title = who.text(m.title(plainColor));
        v.inventory = m.kind == MenuSpec.Kind.HOPPER ? Bukkit.createInventory(v, InventoryType.HOPPER, title)
                : m.kind == MenuSpec.Kind.DISPENSER ? Bukkit.createInventory(v, InventoryType.DISPENSER, title) : Bukkit.createInventory(v, m.size, title);
        render(v);
        if (old != null) {
            old.stop();
        }
        open.put(u, v); // first: the close of the old window is then not taken for leaving the menus
        p.openInventory(v.inventory);
        if (p.getOpenInventory().getTopInventory() != v.inventory) { // another plugin did not let it open
            open.remove(u, v);
            return false;
        }
        sound(p, m.openSound);
        if (m.refresh > 0) {
            v.timer = plugin.sched().entityTimer(p, () -> {
                if (open.get(u) == v) {
                    render(v);
                }
            }, m.refresh);
        }
        if (!m.openActions.isEmpty()) {
            run(p, v, m.id + "/open-actions", m.openActions);
        }
        return true;
    }

    /** Puts the items the player is to see now into the window; slots that did not change are left alone. */
    void render(View v) {
        Player p = v.player;
        Who who = new Who(p, v);
        int size = v.inventory.getSize();
        ItemStack[] items = new ItemStack[size];
        Map<Integer, ItemSpec> shown = new HashMap<>();
        for (ItemSpec it : v.spec.items) {
            if (it.page != 0 && it.page != v.page + 1) {
                continue;
            }
            ItemSpec use = Condition.all(it.showIf, who) ? it : it.otherwise;
            if (use == null) {
                continue;
            }
            ItemStack built = null;
            for (int slot : use.slots) {
                if (slot < size && items[slot] == null) {
                    if (built == null) {
                        built = Look.build(use, p, who::text, this::skin);
                    }
                    items[slot] = built.clone();
                    shown.put(slot, use);
                }
            }
        }
        ItemStack border = v.spec.border == null ? null : pane(v.spec.border);
        ItemStack fill = v.spec.fill == null ? null : pane(v.spec.fill);
        for (int slot = 0; slot < size; slot++) {
            if (items[slot] == null) {
                items[slot] = border != null && Slots.border(slot, size) ? border.clone() : fill == null ? null : fill.clone();
            }
        }
        v.shown = shown;
        for (int slot = 0; slot < size; slot++) {
            ItemStack now = v.inventory.getItem(slot);
            if (now == null ? items[slot] != null : !now.equals(items[slot])) {
                v.inventory.setItem(slot, items[slot]);
            }
        }
    }

    private static ItemStack pane(String line) {
        ItemStack item = me.tearsmilk.startyfy.gui.Icons.look(line, Material.GRAY_STAINED_GLASS_PANE);
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            item.setItemMeta(meta);
        }
        return item;
    }

    /** The skin of a name for a head; null until it has been found (the menus are drawn again then). */
    private Skin skin(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) { // the skin he wears here, which is not always the one of the licence with his name
            return plugin.skins().of(online);
        }
        String key = name.toLowerCase(Locale.ROOT);
        Optional<Skin> known = skins.get(key);
        if (known != null) {
            return known.orElse(null);
        }
        skins.put(key, Optional.empty());
        try {
            plugin.skins().find(name).thenAccept(found -> {
                if (found != null) {
                    skins.put(key, Optional.of(found));
                    for (View v : open.values()) {
                        plugin.sched().entity(v.player, () -> {
                            if (open.get(v.player.getUniqueId()) == v) {
                                render(v);
                            }
                        });
                    }
                }
            });
        } catch (RuntimeException e) {
            plugin.getLogger().fine("skin of " + name + ": " + e);
        }
        return null;
    }

    private static void sound(Player p, String line) {
        if (line == null || line.trim().isEmpty()) {
            return;
        }
        String[] w = line.trim().split("\\s+");
        try {
            float volume = w.length > 1 ? Float.parseFloat(w[1]) : 1f;
            float pitch = w.length > 2 ? Float.parseFloat(w[2]) : 1f;
            p.playSound(p.getLocation(), w[0].toLowerCase(Locale.ROOT), volume, pitch);
        } catch (RuntimeException e) {
            // a wrong number: no sound
        }
    }

    /** The owner's own text of the menu, else the one of the language file. */
    private void deny(Player p, String own, String key, Who who) {
        if (own != null) {
            if (!own.isEmpty()) {
                p.sendMessage(who != null ? who.text(own) : Messages.format(p, own));
            }
        } else {
            plugin.messages().send(p, key);
        }
        sound(p, denySound);
    }

    // ---------------------------------------------------------------- clicks

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof View)) {
            return;
        }
        event.setCancelled(true); // number keys, double clicks, shift from below, creative: nothing moves
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        Player p = (Player) event.getWhoClicked();
        View v = open.get(p.getUniqueId());
        if (v == null || v.inventory != top || event.getClickedInventory() != top) {
            return;
        }
        ItemSpec it = v.shown.get(event.getSlot());
        String kind = kind(event.getClick());
        if (it == null || kind == null || !it.clickable() && it.deny == null) {
            return;
        }
        if (!gate.pass(p.getUniqueId(), System.nanoTime())) {
            return;
        }
        int slot = event.getSlot();
        plugin.sched().entity(p, () -> click(p, v, it, kind, slot)); // opening and closing windows inside the event is not safe
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClickLast(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) {
            event.setCancelled(true); // whatever another plugin decided
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDragLast(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        UUID u = event.getPlayer().getUniqueId();
        View v = open.get(u);
        if (v != null && v.inventory == event.getInventory() && open.remove(u, v)) {
            v.stop();
            history.remove(u);
            if (event.getPlayer() instanceof Player) {
                sound((Player) event.getPlayer(), v.spec.closeSound);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID u = event.getPlayer().getUniqueId();
        View v = open.remove(u);
        if (v != null) {
            v.stop();
        }
        history.remove(u);
        gate.forget(u);
    }

    static String kind(ClickType type) {
        switch (type) {
            case LEFT:
                return "left";
            case RIGHT:
                return "right";
            case SHIFT_LEFT:
                return "shift-left";
            case SHIFT_RIGHT:
                return "shift-right";
            case MIDDLE:
                return "middle";
            case DROP:
            case CONTROL_DROP:
                return "drop";
            default:
                return null; // number keys, double clicks, the offhand key: only cancelled
        }
    }

    /** Middle click and the drop key answer only with their own lists, not with the one for any click. */
    static List<Action> actions(ItemSpec it, String kind) {
        if (kind.equals("middle") || kind.equals("drop")) {
            List<Action> own = it.clicks.get(kind);
            return own == null ? Collections.<Action>emptyList() : own;
        }
        return it.actions(kind);
    }

    private void click(Player p, View v, ItemSpec it, String kind, int slot) {
        if (open.get(p.getUniqueId()) != v) {
            return; // the menu has changed in the meantime
        }
        Who who = new Who(p, v);
        if (!Condition.all(it.clickIf, who)) {
            deny(p, it.deny, "custom.denied", who);
            return;
        }
        List<Action> list = actions(it, kind);
        if (list.isEmpty()) {
            if (it.deny != null && !it.clickable()) { // a locked look (an else-item) says why
                deny(p, it.deny, "custom.denied", who);
            }
            return;
        }
        if (it.confirm != null) {
            confirm(p, v, it, list, slot, who);
        } else {
            run(p, v, v.spec.id + "/" + it.key, list);
        }
    }

    /** A window that asks first: yes runs the actions in the menu again, no goes back to it. */
    private void confirm(Player p, View v, ItemSpec it, List<Action> list, int slot, Who who) {
        String question = who.text(it.confirm.isEmpty() ? plugin.messages().raw("custom.confirm", "?") : it.confirm);
        Menu menu = plugin.icons().menu(p, "custom-confirm", 3, "text", question);
        ItemStack shown = v.inventory.getItem(slot);
        if (shown != null) {
            menu.put(13, shown.clone(), null);
        }
        String id = v.spec.id;
        int page = v.page;
        menu.put(11, plugin.icons().button(p, "custom-confirm", "yes", Material.LIME_CONCRETE, "text", question), (pl, type) -> {
            if (open(pl, id, page, How.KEEP, true)) {
                View again = open.get(pl.getUniqueId());
                Who now = new Who(pl, again);
                if (!Condition.all(it.clickIf, now)) {
                    deny(pl, it.deny, "custom.denied", now);
                } else {
                    run(pl, again, id + "/" + it.key, list);
                }
            }
        });
        menu.put(15, plugin.icons().button(p, "custom-confirm", "no", Material.RED_CONCRETE), (pl, type) -> open(pl, id, page, How.KEEP, true));
        open.remove(p.getUniqueId(), v); // the window changes, the way back stays
        v.stop();
        plugin.menus().open(p, menu);
    }

    private void run(Player p, View v, String where, List<Action> list) {
        Doer doer = new Doer(p, v, where, list);
        Steps.run(list, doer, () -> {
            doer.finish();
            if (open.get(p.getUniqueId()) == v) {
                render(v); // money, groups and the rest may have changed
            }
        });
    }

    private void back(Player p) {
        Deque<Place> back = history.get(p.getUniqueId());
        Place to = back == null ? null : back.poll();
        if (to == null) {
            p.closeInventory();
        } else {
            open(p, to.id, to.page, How.KEEP, false);
        }
    }

    private void page(Player p, View v, int step) {
        if (open.get(p.getUniqueId()) != v) {
            return;
        }
        int next = Math.max(0, Math.min(v.page + step, v.spec.pages - 1));
        if (next == v.page) {
            return;
        }
        if (v.spec.title.contains("{page")) { // the title says the page: a new window
            open(p, v.spec.id, next, How.KEEP, true);
        } else {
            v.page = next;
            render(v);
        }
    }

    /** The actions of one click. On the thread of the player. */
    private final class Doer implements Steps.Doer {

        final Player p;
        final View v;
        final String where;
        final List<Action> list;
        final Who who;
        /** The purchase whose reward is running now, 0 = none. */
        long purchase;

        Doer(Player p, View v, String where, List<Action> list) {
            this.p = p;
            this.v = v;
            this.where = where;
            this.list = list;
            this.who = new Who(p, v);
        }

        @Override
        public void later(long ticks, Runnable then) {
            plugin.sched().entityLater(p, then, ticks);
        }

        /** A command line: only words a player cannot choose. */
        String line(String text) {
            return Words.fill(text, w -> SAFE.contains(w) ? who.word(w) : null);
        }

        @Override
        public void run(Action a, Runnable next) {
            switch (a.type) {
                case CLOSE:
                    p.closeInventory();
                    break;
                case MENU:
                    open(p, a.arg, 0, How.PUSH, false);
                    break;
                case BACK:
                    back(p);
                    break;
                case REFRESH:
                    if (open.get(p.getUniqueId()) == v) {
                        render(v);
                    }
                    break;
                case NEXT_PAGE:
                    page(p, v, 1);
                    break;
                case PREV_PAGE:
                    page(p, v, -1);
                    break;
                case PLAYER:
                    p.performCommand(line(a.arg));
                    break;
                case CONSOLE:
                    console(line(a.arg), next);
                    return;
                case GROUP:
                    console(group(a.arg), next);
                    return;
                case MESSAGE:
                    p.sendMessage(who.text(a.arg));
                    break;
                case BROADCAST: {
                    String text = who.text(a.arg);
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        o.sendMessage(text);
                    }
                    Bukkit.getConsoleSender().sendMessage(text);
                    break;
                }
                case SOUND:
                    sound(p, a.arg);
                    break;
                case TITLE: {
                    String[] parts = a.arg.split("\\|", 2);
                    p.sendTitle(who.text(parts[0].trim()), parts.length > 1 ? who.text(parts[1].trim()) : "", 10, 60, 20);
                    break;
                }
                case ACTIONBAR:
                    Compat.actionBar(p, who.text(a.arg));
                    break;
                case WARP:
                    p.performCommand("warp " + line(a.arg));
                    break;
                case HOME:
                    p.performCommand(a.arg.isEmpty() ? "home" : "home " + line(a.arg));
                    break;
                case TAKE_MONEY:
                case TAKE_AMETHYSTS:
                case TAKE_CREDITS:
                    if (!buy(a)) {
                        return; // the rest is the reward of what was not paid
                    }
                    break;
                case GIVE_MONEY:
                case GIVE_AMETHYSTS:
                case GIVE_CREDITS: {
                    String currency = currency(a.type);
                    if (give(currency, p.getUniqueId(), p.getName(), a.number, "menu " + where)) {
                        plugin.messages().send(p, "custom.got-" + currency, "sum", plugin.messages().number(a.number));
                    } else {
                        plugin.messages().send(p, "custom." + currency + "-off");
                    }
                    break;
                }
                default:
                    break;
            }
            next.run();
        }

        private String group(String arg) {
            String[] w = arg.trim().split("\\s+", 2);
            return groupCommand.replace("{player}", p.getName()).replace("{group}", w[0]).replace("{time}", w.length > 1 ? w[1] : "").trim();
        }

        private void console(String command, Runnable next) {
            Runnable dispatch = () -> {
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                } catch (RuntimeException e) {
                    plugin.trouble("Menu " + where + ": console: " + command, e);
                }
            };
            if (!plugin.sched().isFolia()) {
                dispatch.run();
                next.run();
            } else { // the console has its own thread there; the next action waits for it
                plugin.sched().global(() -> {
                    dispatch.run();
                    plugin.sched().entity(p, next);
                });
            }
        }

        /** Takes the price of what follows. The book has the purchase before and after, so a crash in between is settled later. */
        private boolean buy(Action a) {
            finish();
            String currency = currency(a.type);
            if (purchases == null) {
                plugin.messages().send(p, "command.error");
                return false;
            }
            if (!ready(currency)) {
                plugin.messages().send(p, "custom." + currency + "-off");
                deny(p, "", null, who);
                return false;
            }
            long id;
            try {
                id = purchases.begin(currency, p.getUniqueId(), p.getName(), a.number, where);
            } catch (IOException e) {
                plugin.trouble("data/menu-purchases.txt", e);
                plugin.messages().send(p, "command.error");
                return false;
            }
            boolean paid = take(currency, p, a.number, "menu#" + id + " " + where);
            try {
                if (!paid) {
                    purchases.end(id, 'F');
                } else {
                    purchases.taken(id, rewards(a));
                }
            } catch (IOException e) {
                plugin.trouble("data/menu-purchases.txt", e);
            }
            if (!paid) {
                plugin.messages().send(p, "custom.not-enough-" + currency, "sum", plugin.messages().number(a.number), "has", have(currency));
                deny(p, "", null, who);
                return false;
            }
            purchase = id;
            plugin.messages().send(p, "custom.paid-" + currency, "sum", plugin.messages().number(a.number));
            return true;
        }

        private String have(String currency) {
            switch (currency) {
                case "credits":
                    return String.valueOf(who.credits());
                case "amethysts":
                    return String.valueOf(who.amethysts());
                default:
                    return plugin.messages().number(who.money());
            }
        }

        /** The console commands after this price, up to the next price: what a crash must not swallow. */
        private List<String> rewards(Action a) {
            List<String> out = new ArrayList<>();
            boolean after = false;
            for (Action each : list) {
                if (each == a) {
                    after = true;
                } else if (after && each.takes()) {
                    break;
                } else if (after && each.type == Action.Type.CONSOLE) {
                    out.add(line(each.arg));
                } else if (after && each.type == Action.Type.GROUP) {
                    out.add(group(each.arg));
                }
            }
            return out;
        }

        /** The reward of the running purchase is out. */
        void finish() {
            long id = purchase;
            purchase = 0;
            if (id != 0 && purchases != null) {
                try {
                    purchases.end(id, 'D');
                } catch (IOException e) {
                    plugin.trouble("data/menu-purchases.txt", e);
                }
            }
        }
    }

    // ---------------------------------------------------------------- currencies

    private static String currency(Action.Type type) {
        switch (type) {
            case TAKE_AMETHYSTS:
            case GIVE_AMETHYSTS:
                return "amethysts";
            case TAKE_CREDITS:
            case GIVE_CREDITS:
                return "credits";
            default:
                return "money";
        }
    }

    private boolean ready(String currency) {
        switch (currency) {
            case "credits":
                return Credits.ready();
            case "amethysts":
                return plugin.rubies().available();
            default:
                return plugin.economy().resolve(null) != null;
        }
    }

    /** All or nothing, written into the journal of the currency with the reason. */
    private boolean take(String currency, Player p, double amount, String reason) {
        switch (currency) {
            case "credits":
                return Credits.change(p.getUniqueId(), p.getName(), (long) amount, reason, false) >= 0;
            case "amethysts":
                return plugin.rubies().take(p.getUniqueId(), (long) amount, reason);
            default: {
                Economy e = plugin.economy().resolve(null);
                if (e instanceof BuiltInEconomy) {
                    return ((BuiltInEconomy) e).add(p.getUniqueId(), -amount, reason);
                }
                return e != null && e.withdraw(p, amount);
            }
        }
    }

    private boolean give(String currency, UUID id, String name, double amount, String reason) {
        switch (currency) {
            case "credits":
                return Credits.change(id, name, (long) amount, reason, true) >= 0;
            case "amethysts":
                return plugin.rubies().give(id, (long) amount, reason);
            default: {
                Economy e = plugin.economy().resolve(null);
                if (e instanceof BuiltInEconomy) {
                    return ((BuiltInEconomy) e).add(id, amount, reason);
                }
                return e != null && e.deposit(Bukkit.getOfflinePlayer(id), amount);
            }
        }
    }

    /** Purchases a crash cut in two. Global thread; tries again every minute for an hour while a currency is not there. */
    private void settle(int tries) {
        Purchases book = purchases;
        if (book == null || !on()) {
            return;
        }
        boolean waiting = false;
        for (Purchases.Open o : book.unfinished()) {
            String what = "menu#" + o.id + " (" + o.name + ", " + o.amount + " " + o.currency + ", " + o.where + ")";
            try {
                if (!o.taken) {
                    plugin.getLogger().warning("Purchase " + what + " was cut by a crash before it was known whether the price was taken. "
                            + "Look for menu#" + o.id + " in the journal of the " + o.currency + "; nothing more is done about it.");
                    book.end(o.id, 'R');
                } else if (!ready(o.currency)) {
                    waiting = true;
                } else if (refund) {
                    boolean back = give(o.currency, o.player, o.name, o.amount, "refund menu#" + o.id);
                    plugin.getLogger().warning("Purchase " + what + " was paid, then cut by a crash before its reward: "
                            + (back ? "the price is given back" : "the price could NOT be given back, do it by hand"));
                    if (back) {
                        book.end(o.id, 'R');
                    } else {
                        waiting = true;
                    }
                } else {
                    for (String c : o.rewards) {
                        try {
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c);
                        } catch (RuntimeException e) {
                            plugin.trouble("Reward of " + what + ": " + c, e);
                        }
                    }
                    plugin.getLogger().warning("Purchase " + what + " was paid, then cut by a crash before its reward: the reward is given now (" + o.rewards.size() + " commands)");
                    book.end(o.id, 'R');
                }
            } catch (IOException e) {
                plugin.trouble("data/menu-purchases.txt", e);
                return;
            }
        }
        if (waiting && tries < 60) {
            plugin.sched().globalLater(() -> settle(tries + 1), 20L * 60);
        }
    }

    // ---------------------------------------------------------------- what a player is

    private static int ping(Player p) {
        try {
            return (Integer) Player.class.getMethod("getPing").invoke(p);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /** In this group or a higher one: Yumi knows the order of its groups; LuckPerms gives group.NAME to members and heirs. */
    static boolean groupAtLeast(Player p, String group) {
        if (p.hasPermission("group." + group)) {
            return true;
        }
        String mine = Yumi.group(p.getUniqueId());
        if (mine != null) {
            return Yumi.atLeast(Yumi.groups(), mine, group);
        }
        return Ranks.of(p).group.equalsIgnoreCase(group);
    }

    /** The player who looks at a menu, for its words and conditions. Lives for one drawing or one click. */
    final class Who implements Condition.Subject {

        final Player p;
        final View v;
        private final Map<String, String> words = new HashMap<>();
        private Ranks ranks;

        Who(Player p, View v) {
            this.p = p;
            this.v = v;
        }

        private Ranks ranks() {
            if (ranks == null) {
                ranks = Ranks.of(p);
            }
            return ranks;
        }

        /** A line of the menu with words, placeholders and colours. */
        String text(String line) {
            return Messages.format(p, Words.fill(line, this::word));
        }

        String word(String w) {
            if (words.containsKey(w)) {
                return words.get(w);
            }
            String value = look(w);
            words.put(w, value);
            return value;
        }

        private String look(String w) {
            switch (w) {
                case "player":
                case "name":
                    return p.getName();
                case "displayname":
                    return p.getDisplayName();
                case "uuid":
                    return p.getUniqueId().toString();
                case "world":
                    return p.getWorld().getName();
                case "x":
                    return String.valueOf(p.getLocation().getBlockX());
                case "y":
                    return String.valueOf(p.getLocation().getBlockY());
                case "z":
                    return String.valueOf(p.getLocation().getBlockZ());
                case "ping":
                    return String.valueOf(ping(p));
                case "online":
                    return String.valueOf(Bukkit.getOnlinePlayers().size());
                case "max":
                    return String.valueOf(Bukkit.getMaxPlayers());
                case "page":
                    return String.valueOf(v.page + 1);
                case "pages":
                    return String.valueOf(v.spec.pages);
                case "menu":
                    return v.spec.id;
                case "balance":
                    return plugin.placeholders().get(p, "eco_balance");
                case "money":
                    return plugin.placeholders().get(p, "eco_balance_raw");
                case "group":
                    return ranks().title;
                case "group_id":
                    return ranks().group;
                case "prefix":
                    return ranks().prefix;
                case "suffix":
                    return ranks().suffix;
                default:
                    return plugin.placeholders().get(p, w); // amethysts, credits, clan_..., title..., top_..., rank_..., stats_...
            }
        }

        @Override
        public boolean permission(String node) {
            return p.hasPermission(node);
        }

        @Override
        public boolean group(String group) {
            return groupAtLeast(p, group);
        }

        @Override
        public boolean hasGroup(String group) {
            return Yumi.has(p.getUniqueId(), group) || p.hasPermission("group." + group) && Yumi.group(p.getUniqueId()) == null;
        }

        @Override
        public double money() {
            Economy e = plugin.economy().resolve(null);
            double has = e == null ? 0 : e.balance(p);
            return Double.isNaN(has) ? 0 : has;
        }

        @Override
        public long amethysts() {
            return plugin.rubies().get(p.getUniqueId());
        }

        @Override
        public long credits() {
            try {
                return Long.parseLong(Credits.value(p.getUniqueId()).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        @Override
        public boolean clan() {
            return !Clans.value(p.getUniqueId(), "name").isEmpty();
        }

        @Override
        public boolean title() {
            return !Titles.value(p.getUniqueId()).isEmpty();
        }

        @Override
        public String fill(String text) {
            return Hooks.placeholders(p, Words.fill(text, this::word));
        }

        @Override
        public int page() {
            return v.page;
        }

        @Override
        public int pages() {
            return v.spec.pages;
        }
    }
}
