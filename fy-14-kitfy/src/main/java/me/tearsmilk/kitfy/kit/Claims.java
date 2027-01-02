package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.api.KitBundleUseEvent;
import me.tearsmilk.kitfy.api.KitClaimEvent;
import me.tearsmilk.kitfy.core.Claim;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Delivery;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.core.Part;
import me.tearsmilk.kitfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Every way a player gets something. All of it runs in one go on his thread, and nothing in it waits for the disk. The
 * line of the log is what counts: when the server dies, {@link Returns} brings inventory and money in line with it.
 */
public final class Claims {

    /** The inventory while something is put into it. */
    private static final class Try {
        final PlayerInventory inventory;
        final ItemStack[] old = new ItemStack[41];
        final ItemStack[] now = new ItemStack[41];

        Try(Player p) {
            inventory = p.getInventory();
            for (int i = 0; i < 41; i++) {
                old[i] = inventory.getItem(i);
                now[i] = old[i];
            }
        }

        private void show(ItemStack[] from, ItemStack[] to) {
            for (int i = 0; i < 41; i++) {
                if (from[i] != to[i]) {
                    inventory.setItem(i, to[i]);
                }
            }
        }

        void done() {
            show(old, now);
        }

        void back() {
            show(now, old);
        }
    }

    private final KitFyPlugin plugin;
    /** When somebody last opened a bundle: one click comes once for each hand. */
    private final Map<UUID, Long> opened = new ConcurrentHashMap<>();

    public Claims(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    static String id() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    // ---------------------------------------------------------------- may he?

    /** @return null, or the text that says why this kit cannot be had now, whoever pays for it */
    String closed(Player p, Kit k) {
        if (!plugin.kits().ready()) {
            return "kit.loading";
        }
        if (k == null || !k.enabled) {
            return "kit.unknown";
        }
        if (k.version == null) {
            return "kit.broken";
        }
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR) {
            return "kit.not-now";
        }
        String world = p.getWorld().getName();
        if (nowhere(p) || !k.worlds.isEmpty() && k.worlds.stream().noneMatch(world::equalsIgnoreCase)) {
            return "kit.world";
        }
        return null;
    }

    /** A world without kits: often it has inventories of its own. */
    private boolean nowhere(Player p) {
        return plugin.getConfig().getStringList("disabled-worlds").stream().anyMatch(p.getWorld().getName()::equalsIgnoreCase);
    }

    /** @return null, or the text that says what he lacks; cooldown and money come later */
    public String why(Player p, Kit k) {
        String no = closed(p, k);
        if (no != null) {
            return no;
        }
        return !k.may(p) ? "kit.no-permission" : k.playtime > 0 && played(p) < k.playtime ? "kit.playtime" : null;
    }

    /** Seconds. */
    public static long played(Player p) {
        return p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L; // the name is wrong, it counts ticks
    }

    // ---------------------------------------------------------------- claiming and buying

    /** He gets a bundle; only opening it gives the items. @param kind kit; buy = the price of the bundle; first = for the first join, without permission and price */
    public boolean claim(Player p, Kit k, String kind) {
        boolean buy = kind.equals("buy");
        boolean first = kind.equals("first");
        boolean paid = buy && k != null && k.bundle.price > 0; // a free one is a claim like any other
        String no = paid || first ? closed(p, k) : why(p, k);
        if (no == null && buy && !k.bundle.sell) {
            no = "bundle.not-sold";
        }
        if (no != null) {
            return refuse(p, no, k);
        }
        boolean free = paid || !first && p.hasPermission("kitfy.bypass.cooldown");
        long now = Clock.now();
        Desk desk = plugin.desk();
        Desk.Answer a = free ? new Desk.Answer() : desk.look(p.getUniqueId(), k.rules, now);
        if (a.no != null) { // before the money: nobody should save up for what he cannot have
            return refuse(p, "kit." + a.no.name().toLowerCase(java.util.Locale.ROOT), k, "time", plugin.time(a.wait));
        }
        double price = first || p.hasPermission("kitfy.bypass.price") ? 0 : buy ? k.bundle.price : k.price;
        Economy economy = price > 0 ? plugin.economy().resolve(k.currency) : null;
        double before = economy == null ? 0 : Payer.balance(economy, p);
        if (price > 0 && (economy == null || Double.isNaN(before))) {
            return refuse(p, "kit.no-economy", k);
        }
        price = economy != null && economy.whole() ? Math.ceil(price) : price;
        if (before < price) {
            return refuse(p, "kit.no-money", k, "price", plugin.money(economy, price), "balance", plugin.money(economy, before));
        }
        a = desk.reserve(p.getUniqueId(), p.getName(), id(), k.rules, kind, free, now);
        if (a.no != null) {
            return refuse(p, "kit." + a.no.name().toLowerCase(java.util.Locale.ROOT), k, "time", plugin.time(a.wait));
        }
        Claim claim = a.claim;
        boolean taken = false;
        boolean unclear = false;
        try {
            KitClaimEvent event = new KitClaimEvent(p, k.id, price, buy);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return refuse(p, "kit.cancelled", k);
            }
            if (economy != null) {
                before = Payer.balance(economy, p); // a listener may have paid or taken something
                if (Double.isNaN(before) || before < price) {
                    return refuse(p, "kit.no-economy", k);
                }
            }
            desk.written(claim, price, economy == null ? "" : economy.id(), before);
            if (economy != null) {
                Payer.Answer answer = Payer.take(economy, p, price, before);
                if (answer == Payer.Answer.UNCLEAR) {
                    unclear = true;
                    plugin.getLogger().warning("The economy " + economy.id() + " did not say whether it took " + price + " from " + p.getName() + ". The balance is compared again soon.");
                    return refuse(p, "kit.unfinished", k);
                }
                if (answer == Payer.Answer.REFUSED) {
                    return refuse(p, "kit.not-paid", k);
                }
                taken = true;
            }
            Delivery d = desk.delivery(p.getUniqueId(), p.getName(), kind, k.id, claim.id, now);
            List<Part> parts = Collections.singletonList(Part.bundle(plugin.bundles().create(k.id, bound(p.getUniqueId())).toString()));
            hand(p, d, parts, k.equip, claim);
            taken = false;
            after(p, k, d, buy ? "bundle.bought" : "bundle.claimed", economy == null ? "" : plugin.money(economy, price));
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "The kit " + k.id + " could not be given to " + p.getName() + ", nothing has changed", e);
            return refuse(p, "kit.failed", k);
        } finally {
            if (taken && !Payer.back(economy, p, price)) {
                plugin.getLogger().severe(price + " could not be paid back to " + p.getName() + " (" + economy.id() + "), please do it by hand");
            }
            if (unclear) {
                desk.unclear(claim);
            }
            desk.cancel(claim); // does nothing when it has come to its end
        }
    }

    private boolean refuse(Player p, String path, Kit k, String... values) {
        String[] all = new String[values.length + 4];
        System.arraycopy(values, 0, all, 4, values.length);
        all[0] = "kit";
        all[1] = plugin.name(k);
        all[2] = "playtime";
        all[3] = k == null ? "" : plugin.time(Math.max(0, k.playtime - played(p)) * 1000);
        plugin.messages().send(p, path, all);
        plugin.sound(p, "refused");
        return false;
    }

    /** He has it: a text that cannot be shown changes nothing about that. */
    private void after(Player p, Kit k, Delivery d, String path, String price) {
        try {
            plugin.told(p, k, d, path, price);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Telling " + p.getName() + " about " + d.ref, e);
        }
        if (d.kind.equals("bundle")) {
            run(k, d);
        }
    }

    UUID bound(UUID player) {
        return plugin.getConfig().getBoolean("bundles.bound", false) ? player : null;
    }

    /** Everything a kit has, without what this server cannot make. */
    static List<Part> all(Kit k) {
        List<Part> out = new ArrayList<>();
        for (int i = 0; i < k.version.entries.size(); i++) {
            Version.Entry e = k.version.entries.get(i);
            if (e.code.startsWith("ref:")) {
                out.add(Part.item(k.version.hash, i, Integer.parseInt(e.code.substring(e.code.lastIndexOf('*') + 1))));
            } else {
                ItemStack item = e.item();
                if (item != null) {
                    out.add(Part.item(k.version.hash, i, item.getAmount()));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- items

    /** Null when it cannot be made now: it waits in the box then. */
    private ItemStack item(Player p, Part part) {
        ItemStack out;
        if (!part.bundle.isEmpty()) {
            Tag tag = Tag.parse(part.bundle);
            return tag == null ? null : plugin.bundles().item(tag, p);
        }
        Version v = plugin.contents().get(part.contents);
        out = v == null || part.index >= v.entries.size() ? null : v.entries.get(part.index).item();
        if (out == null) {
            plugin.getLogger().warning("Something for " + p.getName() + " cannot be made now and waits in his box: " + part);
            return null;
        }
        out.setAmount(part.amount);
        List<String> ids = plugin.getConfig().getStringList("fresh-ids");
        ItemMeta meta = ids.isEmpty() ? null : out.getItemMeta();
        if (meta != null) {
            for (String id : ids) {
                String[] f = id.toLowerCase(java.util.Locale.ROOT).split(":", 2);
                NamespacedKey key = f.length == 2 && f[0].matches("[a-z0-9._-]+") && f[1].matches("[a-z0-9/._-]+") ? key(f[0], f[1]) : null;
                if (key != null && meta.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                    meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, UUID.randomUUID().toString());
                }
            }
            out.setItemMeta(meta);
        }
        return out;
    }

    @SuppressWarnings("deprecation")
    private static NamespacedKey key(String space, String name) {
        return new NamespacedKey(space, name);
    }

    private static int slot(KitFyPlugin plugin, Part part) {
        Version v = part.bundle.isEmpty() ? plugin.contents().get(part.contents) : null;
        return v == null || part.index >= v.entries.size() ? -1 : v.entries.get(part.index).slot;
    }

    /**
     * Into the inventory what fits, the rest into the box, and the line of the log. All of it into the box when his
     * inventory is not the right place: a dead player gets a new one.
     *
     * @throws IOException then nothing has changed
     */
    void hand(Player p, Delivery d, List<Part> parts, boolean equip, Claim claim) throws IOException {
        hand(p, d, parts, equip, false, claim);
    }

    /** @param tight see {@link Placer#tight} */
    private void hand(Player p, Delivery d, List<Part> parts, boolean equip, boolean tight, Claim claim) throws IOException {
        Try t = new Try(p);
        boolean fromBox = d.kind.equals("box");
        boolean wait = p.isDead() || nowhere(p);
        // first everything whose own place is free, so that nothing else sits down there
        List<Part> later = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            if (wait) {
                parts.stream().filter(part -> part.bundle.isEmpty() || !gone(part)).forEach(d.box::add);
                break;
            }
            for (Part part : round == 0 ? parts : later) {
                int slot = tight ? Placer.tight(slot(plugin, part)) : slot(plugin, part);
                if (round == 0 && !Placer.own(t.now, slot, equip)) {
                    later.add(part);
                    continue;
                }
                if (!part.bundle.isEmpty() && gone(part)) {
                    if (fromBox) {
                        d.inventory.add(part); // only to get it out of the box
                    }
                    continue;
                }
                ItemStack item = item(p, part);
                int rest = item == null ? part.amount : Placer.put(t.now, item, slot, equip);
                if (rest < part.amount) {
                    d.inventory.add(part.with(part.amount - rest));
                }
                if (rest > 0 && !fromBox) {
                    d.box.add(part.with(rest));
                }
            }
        }
        if (d.kind.equals("bundle") && !d.box.isEmpty()) {
            throw new IllegalStateException("not all of the kit went into the inventory"); // room() has looked, this cannot be
        }
        t.done();
        try {
            plugin.desk().give(d, claim);
        } catch (IOException | RuntimeException e) {
            t.back();
            throw e;
        }
        plugin.returns().mark(p, d.time);
    }

    /** A bundle that was opened already. */
    private boolean gone(Part part) {
        Tag tag = Tag.parse(part.bundle);
        return tag != null && plugin.desk().used(tag.id);
    }

    /** From the console, one tick later, with nothing but the name and the id of the player in them. */
    private void run(Kit k, Delivery d) {
        if (d.commands.isEmpty()) {
            return;
        }
        if (!d.name.matches("[A-Za-z0-9_.*-]{1,32}")) {
            plugin.getLogger().warning("The commands of the kit " + k.id + " do not run for \"" + d.name + "\": this name could change what they do");
            plugin.desk().ran(d.id);
            return;
        }
        plugin.sched().global(() -> {
            for (String line : k.commands) {
                String command = line.replace("{player}", d.name).replace("{uuid}", d.player.toString()).trim();
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.startsWith("/") ? command.substring(1) : command);
                } catch (RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Command of the kit " + k.id + ": " + command, e);
                }
            }
            plugin.desk().ran(d.id);
        });
    }

    // ---------------------------------------------------------------- the box

    /** What did not fit before. @return whether something came out */
    public boolean box(Player p) {
        List<Part> parts = plugin.desk().box(p.getUniqueId());
        if (parts.isEmpty()) {
            plugin.messages().send(p, "box.empty");
            return false;
        }
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || nowhere(p)) {
            plugin.messages().send(p, nowhere(p) ? "kit.world" : "kit.not-now");
            return false;
        }
        Delivery d = plugin.desk().delivery(p.getUniqueId(), p.getName(), "box", "", id(), Clock.now());
        try {
            // tried first: a line that says nothing is not needed
            Try t = new Try(p);
            boolean any = parts.stream().anyMatch(part -> gone(part) || fits(p, t, part));
            if (!any) {
                plugin.messages().send(p, "box.full", "count", String.valueOf(plugin.desk().waiting(p.getUniqueId())));
                return false;
            }
            hand(p, d, parts, true, null);
        } catch (IOException e) {
            plugin.messages().send(p, "kit.failed");
            return false;
        }
        int rest = plugin.desk().waiting(p.getUniqueId());
        plugin.messages().send(p, rest == 0 ? "box.taken" : "box.some", "count", String.valueOf(rest));
        plugin.sound(p, "claimed");
        return true;
    }

    private boolean fits(Player p, Try t, Part part) {
        ItemStack item = item(p, part);
        return item != null && Placer.put(t.now.clone(), item, slot(plugin, part), true) < part.amount;
    }

    // ---------------------------------------------------------------- admins

    /** Somebody who is away finds it in his box. @return what happened, a text path */
    private String give(UUID player, String name, String ref, List<Part> parts) {
        Player online = Bukkit.getPlayer(player);
        Delivery d = plugin.desk().delivery(player, name, "admin", ref, id(), Clock.now());
        if (online == null) {
            return keep(d, parts) ? "admin.given-box" : "kit.failed";
        }
        plugin.sched().player(online, () -> {
            try {
                Delivery now = plugin.desk().delivery(player, name, d.kind, ref, d.id, Clock.now());
                hand(online, now, parts, true, null);
                after(online, null, now, "bundle.received", "");
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, ref + " could not be given to " + name, e);
            }
        }, () -> keep(d, parts));
        return "admin.given";
    }

    /** For somebody who is not here. */
    private boolean keep(Delivery d, List<Part> parts) {
        d.box.addAll(parts);
        try {
            plugin.desk().give(d, null);
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe(d.ref + " could not be given to " + d.name + ": " + e.getMessage());
            return false;
        }
    }

    /** Without any conditions; every one of them has its own id. @param kit id, or "?name". @return what happened, a text path */
    public String bundles(UUID player, String name, String kit, int amount) {
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < amount; i++) {
            parts.add(Part.bundle(plugin.bundles().create(kit, bound(player)).toString()));
        }
        return give(player, name, kit, parts);
    }

    // ---------------------------------------------------------------- bundles

    /** A right click with a bundle in this hand. */
    public void use(Player p, EquipmentSlot hand) {
        PlayerInventory inventory = p.getInventory();
        ItemStack item = hand == EquipmentSlot.OFF_HAND ? inventory.getItemInOffHand() : inventory.getItemInMainHand();
        if (!plugin.bundles().is(item)) {
            return;
        }
        long now = System.nanoTime();
        Long last = opened.get(p.getUniqueId());
        if (last != null && now - last < 200_000_000L) {
            return; // the other hand of the same click
        }
        opened.put(p.getUniqueId(), now);
        Tag tag = plugin.bundles().read(item);
        if (tag == null) {
            refuse(p, "bundle.unknown", null);
            return;
        }
        Desk desk = plugin.desk();
        if (desk.used(tag.id)) {
            put(inventory, hand, null);
            refuse(p, "bundle.used", null);
            return;
        }
        if (tag.expires > 0 && Clock.now() > tag.expires) {
            refuse(p, "bundle.expired", null);
            return;
        }
        if (tag.owner != null && !desk.same(p.getUniqueId(), tag.owner)) {
            refuse(p, "bundle.not-yours", null);
            return;
        }
        Kit k = tag.mystery() ? plugin.bundles().pick(tag) : plugin.kits().get(tag.kit);
        String no = closed(p, k);
        if (no == null && plugin.getConfig().getBoolean("bundles.need-permission", false) && !k.may(p)) {
            no = "kit.no-permission";
        }
        if (no != null) {
            refuse(p, no, k);
            return;
        }
        boolean cooldown = plugin.getConfig().getBoolean("bundles.respect-cooldown", false) && !p.hasPermission("kitfy.bypass.cooldown");
        Desk.Answer a = desk.reserve(p.getUniqueId(), p.getName(), id(), k.rules, "kit", !cooldown, Clock.now());
        if (a.no != null) {
            refuse(p, "kit." + a.no.name().toLowerCase(java.util.Locale.ROOT), k, "time", plugin.time(a.wait));
            return;
        }
        boolean reserved = false;
        ItemStack old = item.clone();
        try {
            KitBundleUseEvent event = new KitBundleUseEvent(p, k.id, tag.id);
            Bukkit.getPluginManager().callEvent(event);
            ItemStack still = hand == EquipmentSlot.OFF_HAND ? inventory.getItemInOffHand() : inventory.getItemInMainHand();
            if (event.isCancelled() || !old.equals(still)) {
                return;
            }
            Boolean tight = room(p, hand, k);
            if (tight == null) {
                return; // he keeps it as it is
            }
            reserved = desk.use(tag.id);
            put(inventory, hand, null); // a stack of one id is a copy of it: the whole of it is worth one use
            if (!reserved) {
                refuse(p, "bundle.used", null);
                return;
            }
            if (cooldown) {
                desk.written(a.claim, 0, "", 0);
            }
            Delivery d = desk.delivery(p.getUniqueId(), p.getName(), "bundle", tag.id, a.claim.id, Clock.now());
            d.commands = k.commands.isEmpty() ? "" : k.id;
            hand(p, d, all(k), k.equip, tight, a.claim);
            reserved = false;
            after(p, k, d, tag.mystery() ? "bundle.opened-mystery" : "bundle.opened", "");
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "A bundle of " + p.getName() + " could not be opened, he keeps it", e);
            put(inventory, hand, old);
            refuse(p, "kit.failed", k);
        } finally {
            if (reserved) {
                desk.unuse(tag.id);
            }
            desk.cancel(a.claim);
        }
    }

    /** How the whole kit fits once the bundle is gone out of the hand: false = as in the kit, true = tight. Null when it does not, he is told what it takes. */
    private Boolean room(Player p, EquipmentSlot hand, Kit k) {
        ItemStack[] now = new Try(p).now;
        int before = Placer.free(now);
        now[hand == EquipmentSlot.OFF_HAND ? 40 : p.getInventory().getHeldItemSlot()] = null;
        List<ItemStack> items = new ArrayList<>();
        List<Integer> slots = new ArrayList<>();
        boolean worn = false;
        for (Part part : all(k)) {
            ItemStack item = item(p, part);
            if (item == null) { // the plugin it comes from is not ready
                refuse(p, "kit.failed", k);
                return null;
            }
            int slot = slot(plugin, part);
            worn |= slot >= 36 && slot <= 40 && k.equip && !Placer.own(now, slot, true);
            items.add(item);
            slots.add(slot);
        }
        if (Placer.all(now.clone(), items, slots, k.equip) == 0) {
            return false;
        }
        int more = Placer.all(now, items, Placer.tight(slots), k.equip);
        if (more == 0) {
            return true;
        }
        refuse(p, worn ? "bundle.no-room-worn" : "bundle.no-room", k, "need", String.valueOf(before + more), "free", String.valueOf(before));
        return null;
    }

    private static void put(PlayerInventory inventory, EquipmentSlot hand, ItemStack item) {
        if (hand == EquipmentSlot.OFF_HAND) {
            inventory.setItemInOffHand(item);
        } else {
            inventory.setItemInMainHand(item);
        }
    }

    void forget(UUID player) {
        opened.remove(player);
    }
}
