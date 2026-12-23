package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Request;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.event.VolcanoService;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.util.Items;
import me.tearsmilk.eventyfy.util.Mark;
import me.tearsmilk.eventyfy.util.Messages;
import me.tearsmilk.eventyfy.util.Params;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An item that calls an event. From the click until the mountain begins to grow it is kept in the storage: then it is
 * spent, and whatever else happens (no place, stopped, a crash) it comes back.
 */
public final class Seeds implements Listener {

    /** One sort of seeds. */
    public static final class Seed {
        /** "random", "random_volcano", "random_tree" or the id of the kind. */
        public final String id;
        /** Null: a random one. */
        public final VolcanoKind kind;
        /** Null: any event. */
        public final EventType event;
        public final double price;
        public final String currency;
        /** Whether the shop has it. */
        public final boolean sold;
        final String item;

        Seed(String id, VolcanoKind kind, EventType event, Params p, String item) {
            this.id = id;
            this.kind = kind;
            this.event = event;
            price = p.number("price", 8000, 0, 1e12);
            currency = p.string("currency", "default");
            sold = p.flag("shop", true);
            this.item = p.string("item", item);
            p.finish();
        }
    }

    private final EventyFyPlugin plugin;
    private final Claims claims;
    private final Mark key;
    private volatile Map<String, Seed> seeds = Collections.emptyMap();
    /** Players whose seed is between the inventory and the volcano. */
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> clicked = new ConcurrentHashMap<>();

    Seeds(EventyFyPlugin plugin, Claims claims) {
        this.plugin = plugin;
        this.claims = claims;
        this.key = new Mark(plugin, "seed");
    }

    void reload(Problems problems) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("seed");
        Map<String, Seed> read = new LinkedHashMap<>();
        String item = s.getString("item", "");
        read.put("random", random(s, "random", null, item.isEmpty() ? "FIREWORK_ROCKET glow" : item, problems));
        for (EventType e : EventType.values()) {
            read.put("random_" + e.key(), random(s, "random_" + e.key(), e, item.isEmpty() ? e == EventType.TREE ? "SPRUCE_SAPLING glow" : "FIRE_CHARGE glow" : item, problems));
        }
        for (VolcanoKind k : plugin.kinds().all()) { // a kind can have its own block, all others share one
            String own = s.isConfigurationSection("kinds." + k.id) ? "kinds." + k.id : "kind";
            read.put(k.id, new Seed(k.id, k, k.event, new Params(s.getConfigurationSection(own), "config.yml, seed, " + own, problems), item.isEmpty() ? k.icon + " glow" : item));
        }
        ConfigurationSection kinds = s.getConfigurationSection("kinds");
        if (kinds != null) {
            for (String id : kinds.getKeys(false)) {
                if (!read.containsKey(id)) {
                    problems.add("config.yml, seed, kinds", "there is no volcano and no tree '" + id + "'");
                }
            }
        }
        seeds = Collections.unmodifiableMap(read);
    }

    private static Seed random(ConfigurationSection s, String id, EventType event, String item, Problems problems) {
        String block = s.isConfigurationSection(id) ? id : "random";
        return new Seed(id, null, event, new Params(s.getConfigurationSection(block), "config.yml, seed, " + block, problems), item);
    }

    public Collection<Seed> all() {
        return seeds.values();
    }

    /** Null when there is none. */
    public Seed get(String id) {
        return id == null ? null : seeds.get(id.toLowerCase(Locale.ROOT));
    }

    public ItemStack item(Seed seed, int amount) {
        ItemStack out = Items.parse(seed.item);
        out = out == null ? new ItemStack(Material.MAGMA_CREAM) : out;
        ItemMeta meta = out.getItemMeta();
        String kind = seed.kind == null ? "" : seed.kind.name;
        String sort = seed.kind != null ? "" : seed.event == null ? "-any" : "-random";
        meta.setDisplayName(Messages.format(null, plugin.messages().raw(seed.event, "seed.name" + sort, "{kind}"), "kind", kind));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList(seed.event, "seed.lore" + sort)) {
            lore.add(Messages.format(null, line, "kind", kind));
        }
        meta.setLore(lore);
        key.set(meta.getPersistentDataContainer(), PersistentDataType.STRING, seed.id);
        out.setItemMeta(meta);
        out.setAmount(amount);
        return out;
    }

    /** Id of the seed this item is, or null. */
    public String of(ItemStack item) {
        ItemMeta meta = item == null || !item.hasItemMeta() ? null : item.getItemMeta();
        if (meta == null) {
            return null;
        }
        String id = key.get(meta.getPersistentDataContainer(), PersistentDataType.STRING);
        // sold by VolcanoFy as "any volcano"
        return "random".equals(id) && key.old(meta.getPersistentDataContainer(), PersistentDataType.STRING) ? "random_volcano" : id;
    }

    /** The player uses the seed in his main hand. On his thread. */
    public void use(Player p) {
        Messages m = plugin.messages();
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - clicked.getOrDefault(id, 0L) < 500) {
            return; // a held button
        }
        clicked.put(id, now);
        Seed seed = get(of(p.getInventory().getItemInMainHand()));
        if (seed == null) {
            m.send(p, "seed.unknown");
            return;
        }
        if (!plugin.volcanoes().ready()) {
            m.send(p, "seed.busy");
            return;
        }
        if (!active.add(id)) {
            m.send(p, "seed.wait");
            return;
        }
        Location at = p.getLocation().getBlock().getLocation();
        claims.deposit(p, m.raw(seed.event, "seed.source", ""), done -> {
            if (done == null) {
                active.remove(id);
                return;
            }
            Request r = new Request(seed.kind, seed.event, Request.Source.SEED, at, Math.max(16, plugin.getConfig().getInt("seed.around")), id, p.getName()) {
                @Override
                public void placed(Volcano v) {
                    tell(p, v.kind.event, "seed.placed", plugin.volcanoes().values(v));
                }

                @Override
                public void started(Volcano v) {
                    active.remove(id);
                    claims.used(done);
                }

                @Override
                public void failed(String reason) {
                    active.remove(id);
                    claims.back(done, () -> m.send(p, seed.event, "seed.back", "reason", m.raw("fail." + reason, reason)));
                }
            };
            VolcanoService.Answer a = plugin.volcanoes().start(r);
            if (a == VolcanoService.Answer.ACCEPTED) {
                tell(p, seed.event, "seed.looking");
            } else {
                active.remove(id);
                claims.back(done, () -> m.send(p, seed.event, a == VolcanoService.Answer.BUSY ? "seed.busy" : "seed.impossible"));
            }
        });
    }

    private void tell(Player p, EventType event, String text, String... values) {
        if (p.isOnline()) {
            plugin.messages().send(p, event, text, values);
        }
    }

    // ---------------------------------------------------------------- what else could be done with it

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.RIGHT_CLICK_AIR || of(event.getItem()) == null) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY); // never thrown, eaten or placed
        boolean door = event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock().getType().isInteractable() && !event.getPlayer().isSneaking();
        if (event.getHand() == EquipmentSlot.HAND && !door) {
            event.setCancelled(true);
            use(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntity(PlayerInteractEntityEvent event) {
        int slot = event.getHand() == EquipmentSlot.HAND ? event.getPlayer().getInventory().getHeldItemSlot() : 40;
        if (of(event.getPlayer().getInventory().getItem(slot)) != null) {
            event.setCancelled(true); // not into a frame, a stand or an allay
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (of(event.getItemInHand()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (of(event.getItem()) != null) {
            event.setCancelled(true); // a dispenser would shoot it
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack i : event.getInventory().getMatrix()) {
            if (of(i) != null) {
                event.getInventory().setResult(null);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        if (of(event.getContents().getIngredient()) != null) {
            event.setCancelled(true);
        }
    }
}
