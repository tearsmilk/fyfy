package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The shop of claim upgrades: right click on a claim block, or /ps upgrade. Each upgrade is bought for a while (again =
 * longer), for levels of experience (left click) or amethysts (right click), and works for the people inside the claim.
 * A purchase is on the disk before it is paid, so a crash can only give it away, never take the price for nothing.
 */
final class ClaimBoosts implements Listener {

    enum Who { MEMBERS, STRANGERS }

    static final class Boost {
        final String id;
        final String item;
        final int slot;
        final int levels;
        final long amethysts;
        final Set<String> tiers;
        /** null = no potion effect. */
        final PotionEffectType effect;
        final int amplifier;
        final Who who;
        final double damage;
        final double xp;
        final boolean notice;

        Boost(String id, String item, int slot, int levels, long amethysts, Set<String> tiers, PotionEffectType effect, int amplifier, Who who,
              double damage, double xp, boolean notice) {
            this.id = id;
            this.item = item;
            this.slot = slot;
            this.levels = levels;
            this.amethysts = amethysts;
            this.tiers = tiers;
            this.effect = effect;
            this.amplifier = amplifier;
            this.who = who;
            this.damage = damage;
            this.xp = xp;
            this.notice = notice;
        }
    }

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    private volatile Map<String, Boost> boosts = Collections.emptyMap();
    private volatile long length = 3_600_000L;
    private volatile int pulse = 140;
    /** Effects this module gave, with their strength, to take them away again. */
    private final Map<UUID, Map<PotionEffectType, Integer>> given = new ConcurrentHashMap<>();

    ClaimBoosts(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    void reload(ConfigurationSection s, Problems problems) {
        Map<String, Boost> out = new LinkedHashMap<>();
        length = s == null ? 3_600_000L : Math.max(1, s.getLong("minutes", 60)) * 60_000L;
        pulse = s == null ? 140 : Math.max(40, s.getInt("pulse-ticks", 140));
        ConfigurationSection list = s == null ? null : s.getConfigurationSection("list");
        for (String id : list == null ? Collections.<String>emptySet() : list.getKeys(false)) {
            ConfigurationSection b = list.getConfigurationSection(id);
            String where = "upgrades.list." + id;
            if (b == null) {
                continue;
            }
            PotionEffectType effect = null;
            if (b.contains("effect")) {
                effect = Compat.effect(b.getString("effect"));
                if (effect == null) {
                    problems.add("modules/claims.yml", where + ".effect: unknown effect " + b.getString("effect"));
                    continue;
                }
            }
            Set<String> tiers = new LinkedHashSet<>();
            b.getStringList("tiers").forEach(t -> tiers.add(t.toLowerCase(Locale.ROOT)));
            int slot = b.getInt("slot", -1);
            if (slot < 0 || slot > 26) {
                problems.add("modules/claims.yml", where + ".slot: 0-26 - " + slot);
                continue;
            }
            out.put(id.toLowerCase(Locale.ROOT), new Boost(id.toLowerCase(Locale.ROOT), b.getString("item", "PAPER"), slot, Math.max(0, b.getInt("levels")),
                    Math.max(0, b.getLong("amethysts")), tiers, effect, Math.max(0, b.getInt("level", 1) - 1),
                    "strangers".equalsIgnoreCase(b.getString("for")) ? Who.STRANGERS : Who.MEMBERS,
                    b.getDouble("damage-percent") / 100, b.getDouble("xp-percent") / 100, b.getBoolean("notice")));
        }
        boosts = out;
    }

    Map<String, Boost> all() {
        return boosts;
    }

    /** Milliseconds left, 0 = not running. */
    static long left(Claim c, String id, long now) {
        Long until = c.boosts.get(id);
        return until == null ? 0 : Math.max(0, until - now);
    }

    static boolean on(Claim c, String id) {
        return left(c, id, System.currentTimeMillis()) > 0;
    }

    /** The claim with this upgrade running longer: from its end, or from now when it is over. No Bukkit. */
    static Map<String, Long> longer(Map<String, Long> before, String id, long now, long length) {
        Map<String, Long> next = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : before.entrySet()) {
            if (e.getValue() > now) {
                next.put(e.getKey(), e.getValue());
            }
        }
        Long until = next.get(id);
        next.put(id, Math.max(now, until == null ? 0 : until) + length);
        return Collections.unmodifiableMap(next);
    }

    /** Takes back only this purchase: the hour it added, where nobody has changed the entry since. Other upgrades stay. */
    private void undo(Claim c, String id, Long mine, long now) {
        synchronized (claims) {
            Long until = c.boosts.get(id);
            if (until == null || mine == null || !until.equals(mine)) {
                if (until != null) {
                    Map<String, Long> next = new LinkedHashMap<>(c.boosts);
                    next.put(id, Math.max(now, until - length)); // another hour came on top: take only this one
                    c.boosts = Collections.unmodifiableMap(next);
                }
            } else {
                Map<String, Long> next = new LinkedHashMap<>(c.boosts);
                long back = until - length;
                if (back > now) {
                    next.put(id, back);
                } else {
                    next.remove(id);
                }
                c.boosts = Collections.unmodifiableMap(next);
            }
        }
        claims.syncGroup(c);
    }

    /** Running upgrades of the claim: "name (time)" for each, or the word for none. */
    String running(Claim c) {
        long now = System.currentTimeMillis();
        List<String> out = new ArrayList<>();
        for (Boost b : boosts.values()) {
            long left = left(c, b.id, now);
            if (left > 0) {
                out.add(Messages.format(null, plugin.messages().raw("gui.claim-upgrades." + b.id + ".name", b.id)) + Messages.format(null, " &#9AA4B2(" + plugin.messages().time(left / 1000) + ")"));
            }
        }
        return out.isEmpty() ? plugin.messages().raw("claims.nobody", "-") : String.join(Messages.format(null, "&#9AA4B2, "), out);
    }

    // ---------------------------------------------------------------- the shop

    private String tierName(String id) {
        String own = plugin.messages().raw("gui.claims.block-" + id + ".name", null);
        return own == null ? id : Messages.format(null, own);
    }

    /** Whether he may buy here: an owner or a member of the claim, or an admin. */
    boolean may(Player p, Claim c) {
        return c.has(p.getUniqueId()) || p.hasPermission(ClaimsModule.ADMIN);
    }

    void open(Player p, Claim c) {
        Messages m = plugin.messages();
        Menu menu = plugin.icons().menu(p, "claim-upgrades", 3, "claim", c.name);
        long now = System.currentTimeMillis();
        String tier = c.block == null ? null : c.kind;
        for (Boost b : boosts.values()) {
            ItemStack item = Icons.look(b.item, Material.PAPER);
            ItemMeta meta = item.getItemMeta();
            if (meta instanceof PotionMeta) {
                ((PotionMeta) meta).setColor(Color.fromRGB(0xC9D1D9));
            }
            String path = "gui.claim-upgrades." + b.id;
            meta.setDisplayName(Messages.format(p, m.raw(path + ".name", b.id)));
            List<String> lore = new ArrayList<>();
            lore.add("");
            lore.add(Messages.format(p, m.raw("gui.claim-upgrades.feature", "Особенность:")));
            for (String line : m.rawList(path + ".about")) {
                lore.add(Messages.format(p, line));
            }
            lore.add("");
            lore.add(Messages.format(p, m.raw("gui.claim-upgrades.for", "Доступен для:")));
            List<String> names = new ArrayList<>();
            b.tiers.forEach(t -> names.add(tierName(t)));
            for (int i = 0; i < names.size(); i++) { // one per line: a long line would make the tooltip as wide as the screen
                lore.add(Messages.format(p, m.raw("gui.claim-upgrades.tier-line", " &#9AA4B2- {tier}&#9AA4B2{end}")
                        .replace("{end}", i + 1 < names.size() ? ";" : ".")).replace("{tier}", names.get(i)));
            }
            lore.add("");
            long left = left(c, b.id, now);
            if (left > 0) {
                lore.add(Messages.format(p, m.raw("gui.claim-upgrades.running", "{time}"), "time", m.time(left / 1000)));
            }
            if (tier == null || !b.tiers.contains(tier)) {
                lore.add(Messages.format(p, m.raw("gui.claim-upgrades.not-here", ""), "tier", tier == null ? m.raw("claims.no-block", "-") : tierName(tier)));
            } else {
                String hours = time(length);
                lore.add(Messages.format(p, m.raw("gui.claim-upgrades.buy-levels", ""), "time", hours, "levels", String.valueOf(b.levels)));
                lore.add(Messages.format(p, m.raw("gui.claim-upgrades.buy-amethysts", ""), "time", hours, "amethysts", m.number(b.amethysts)));
            }
            meta.setLore(lore);
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
            menu.put(b.slot, item, (pl, type) -> {
                buy(pl, c, b, type);
                Claim now2 = claims.index().byName(c.name);
                if (now2 != null) {
                    open(pl, now2);
                } else {
                    pl.closeInventory();
                }
            });
        }
        plugin.menus().open(p, menu);
    }

    private String time(long millis) {
        long minutes = millis / 60_000L;
        return minutes % 60 == 0 ? minutes / 60 + plugin.messages().raw("claims.upgrade-hours", "ч.") : minutes + plugin.messages().raw("claims.upgrade-minutes", "мин.");
    }

    /** One click of the shop. On the thread of the player; the menu gives one click per drawing. */
    void buy(Player p, Claim c, Boost b, ClickType type) {
        boolean levels = type.isLeftClick();
        if (!type.isLeftClick() && !type.isRightClick()) {
            return;
        }
        if (claims.index().byName(c.name) != c || !may(p, c)) {
            plugin.messages().send(p, "claims.not-yours", "claim", c.name);
            return;
        }
        if (c.block == null || !b.tiers.contains(c.kind)) {
            plugin.messages().send(p, "claims.upgrade-tier", "upgrade", Messages.format(null, plugin.messages().raw("gui.claim-upgrades." + b.id + ".name", b.id)));
            return;
        }
        String name = Messages.format(null, plugin.messages().raw("gui.claim-upgrades." + b.id + ".name", b.id));
        if (levels ? p.getLevel() < b.levels : !plugin.rubies().available() || plugin.rubies().get(p.getUniqueId()) < b.amethysts) {
            plugin.messages().send(p, levels ? "claims.upgrade-no-levels" : "claims.upgrade-no-amethysts", "levels", String.valueOf(b.levels), "amethysts", plugin.messages().number(b.amethysts));
            return;
        }
        long now = System.currentTimeMillis();
        Long mine;
        synchronized (claims) {
            if (claims.index().byName(c.name) != c || c.block == null) { // removed or replaced in this moment
                plugin.messages().send(p, "claims.not-yours", "claim", c.name);
                return;
            }
            c.boosts = longer(c.boosts, b.id, now, length);
            mine = c.boosts.get(b.id);
        }
        if (!claims.writeNow()) { // the upgrade must be on the disk before the price goes
            undo(c, b.id, mine, now);
            claims.save();
            plugin.messages().send(p, "command.error");
            return;
        }
        boolean paid;
        if (levels) {
            paid = p.getLevel() >= b.levels;
            if (paid) {
                p.setLevel(p.getLevel() - b.levels);
            }
        } else {
            paid = plugin.rubies().take(p.getUniqueId(), b.amethysts, "claim upgrade " + b.id + " for " + c.name);
        }
        if (!paid) {
            undo(c, b.id, mine, now);
            claims.save();
            plugin.messages().send(p, levels ? "claims.upgrade-no-levels" : "claims.upgrade-no-amethysts", "levels", String.valueOf(b.levels), "amethysts", plugin.messages().number(b.amethysts));
            return;
        }
        if (claims.index().byName(c.name) != c) { // the claim went away while he paid: the price comes back
            if (levels) {
                p.setLevel(p.getLevel() + b.levels);
            } else {
                plugin.rubies().give(p.getUniqueId(), b.amethysts, "refund of claim upgrade " + b.id + " for " + c.name);
            }
            plugin.messages().send(p, "claims.not-yours", "claim", c.name);
            return;
        }
        claims.syncGroup(c);
        plugin.messages().send(p, "claims.upgrade-bought", "upgrade", name, "claim", c.name, "time", plugin.messages().time(left(c, b.id, System.currentTimeMillis()) / 1000));
        plugin.sched().entity(p, () -> apply(p));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRightClick(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        Block b = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || b == null || p.isSneaking()
                || event.getItem() != null && event.getItem().getType() == claims.stick) {
            return;
        }
        Claim c = claims.blocks.of(b);
        if (c == null || !may(p, c)) {
            return;
        }
        event.setCancelled(true);
        plugin.sched().entity(p, () -> open(p, c));
    }

    // ---------------------------------------------------------------- what the upgrades do

    /** Every second for every player, on his thread: the effects of the claim he stands in, and none of those he left. */
    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> apply(p));
        }
    }

    void apply(Player p) {
        if (!p.isOnline()) {
            return;
        }
        Claim c = claims.at(p.getLocation());
        Map<PotionEffectType, Integer> want = new HashMap<>();
        if (c != null && c.block != null) {
            boolean member = c.has(p.getUniqueId());
            long now = System.currentTimeMillis();
            for (Boost b : boosts.values()) {
                if (b.effect != null && left(c, b.id, now) > 0 && b.tiers.contains(c.kind) && member == (b.who == Who.MEMBERS)) {
                    want.merge(b.effect, b.amplifier, Math::max);
                }
            }
        }
        Map<PotionEffectType, Integer> had = given.getOrDefault(p.getUniqueId(), Collections.<PotionEffectType, Integer>emptyMap());
        for (Map.Entry<PotionEffectType, Integer> e : want.entrySet()) {
            PotionEffect now = p.getPotionEffect(e.getKey());
            if (now == null || now.getAmplifier() < e.getValue() || now.getAmplifier() == e.getValue() && now.getDuration() < pulse - 40) {
                p.addPotionEffect(new PotionEffect(e.getKey(), pulse, e.getValue(), true, false, true), true);
            }
        }
        for (Map.Entry<PotionEffectType, Integer> e : had.entrySet()) {
            if (!want.containsKey(e.getKey())) {
                PotionEffect now = p.getPotionEffect(e.getKey());
                if (now != null && now.getAmplifier() == e.getValue() && now.getDuration() <= pulse) { // ours, not a potion he drank
                    p.removePotionEffect(e.getKey());
                }
            }
        }
        if (want.isEmpty()) {
            given.remove(p.getUniqueId());
        } else {
            given.put(p.getUniqueId(), want);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        String tail = "|" + p.getUniqueId();
        told.keySet().removeIf(k -> k.endsWith(tail));
        Map<PotionEffectType, Integer> had = given.remove(p.getUniqueId());
        if (had != null) {
            for (Map.Entry<PotionEffectType, Integer> e : had.entrySet()) {
                PotionEffect now = p.getPotionEffect(e.getKey());
                if (now != null && now.getAmplifier() == e.getValue() && now.getDuration() <= pulse) {
                    p.removePotionEffect(e.getKey());
                }
            }
        }
    }

    /** The claim where a member stands and the factor of this kind of upgrade there; 0 = none. */
    private double factor(Player p, boolean damage) {
        Claim c = claims.at(p.getLocation());
        if (c == null || c.block == null || !c.has(p.getUniqueId())) {
            return 0;
        }
        long now = System.currentTimeMillis();
        double sum = 0;
        for (Boost b : boosts.values()) {
            if (left(c, b.id, now) > 0 && b.tiers.contains(c.kind)) {
                sum += damage ? b.damage : b.xp;
            }
        }
        return sum;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity d = event.getDamager();
        Player p = d instanceof Player ? (Player) d : d instanceof Projectile && ((Projectile) d).getShooter() instanceof Player ? (Player) ((Projectile) d).getShooter() : null;
        double f = p == null ? 0 : factor(p, true);
        if (f > 0) {
            event.setDamage(event.getDamage() * (1 + f));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent event) {
        Player p = event.getEntity().getKiller();
        double f = p == null || event.getDroppedExp() <= 0 ? 0 : factor(p, false);
        if (f > 0) {
            event.setDroppedExp(more(event.getDroppedExp(), f));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        double f = event.getExpToDrop() <= 0 ? 0 : factor(event.getPlayer(), false);
        if (f > 0) {
            event.setExpToDrop(more(event.getExpToDrop(), f));
        }
    }

    /** exp * (1 + f), the fraction by chance: on average exactly f more, also for drops of 1 to 4. */
    static int more(int exp, double f, double chance) {
        double v = exp * (1 + f);
        int out = (int) v;
        return chance < v - out ? out + 1 : out;
    }

    private static int more(int exp, double f) {
        return more(exp, f, java.util.concurrent.ThreadLocalRandom.current().nextDouble());
    }

    /** When each stranger was last announced to the owners of each claim. */
    private final Map<String, Long> told = new ConcurrentHashMap<>();
    private static final long NOTICE_QUIET = 60_000L;

    /** A stranger walked in: owners hear of it where the claim has the upgrade for it. */
    void entered(Player p, Claim c) {
        if (c.block == null || c.has(p.getUniqueId())) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Boost b : boosts.values()) {
            if (b.notice && left(c, b.id, now) > 0 && b.tiers.contains(c.kind)) {
                String key = c.name + "|" + p.getUniqueId();
                Long last = told.get(key);
                if (last != null && now - last < NOTICE_QUIET) {
                    return;
                }
                told.put(key, now);
                for (UUID o : c.owners()) {
                    Player owner = Bukkit.getPlayer(o);
                    if (owner != null) {
                        plugin.messages().send(owner, "claims.upgrade-notice", "player", Messages.literal(p.getName()), "claim", c.name);
                    }
                }
                return;
            }
        }
    }
}
