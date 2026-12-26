package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightManager;
import me.tearsmilk.bossfy.fight.FightRequest;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Problems;
import me.tearsmilk.bossfy.util.Weighted;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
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
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The items that call a boss. */
public final class Cores {

    public static final class Core {
        /** "random", "theme:ID" or the id of a boss. */
        public final String id;
        public final BossType boss;
        public final String theme;
        public final double price;
        public final String currency;
        /** Sold in the menu and by /boss buy. */
        public final boolean sold;
        final String item;
        /** Name of the boss, the theme or "random", raw text. */
        public final String target;

        Core(String id, BossType boss, String theme, String target, Params p, double price, String item) {
            this.id = id;
            this.boss = boss;
            this.theme = theme;
            this.target = target;
            this.price = p.number("price", price, 0, 1e12);
            this.currency = p.string("currency", "default");
            this.sold = p.flag("shop", true);
            this.item = p.string("item", item);
            p.finish();
        }
    }

    /** A fight somebody has paid for. */
    static class Summon extends FightRequest {
        final Core core;

        Summon(Core core, BossType boss, String arena, Player p, int countdown) {
            super(boss, arena, Source.CORE, p.getUniqueId(), p.getName(), countdown);
            this.core = core;
        }
    }

    private final BossFyPlugin plugin;
    private final Claims claims;
    private final NamespacedKey key;
    private final Random random = new Random();
    private volatile Map<String, Core> cores = Collections.emptyMap();
    /** Players whose core is between the inventory and the fight. */
    private final Map<UUID, Integer> active = new ConcurrentHashMap<>();
    private final Map<UUID, Long> clicked = new ConcurrentHashMap<>();

    Cores(BossFyPlugin plugin, Claims claims) {
        this.plugin = plugin;
        this.claims = claims;
        this.key = new NamespacedKey(plugin, "core");
    }

    void reload(Problems problems) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("cores");
        Map<String, Core> read = new LinkedHashMap<>();
        String item = s.getString("item");
        read.put("random", new Core("random", null, null, plugin.messages().plain("core.any"), block(s, "random", problems), 3000, item));
        plugin.bosses().themes().forEach((id, name) -> {
            // a theme can have its own block, otherwise all share the one named "theme"
            boolean own = s.isConfigurationSection("themes." + id);
            read.put("theme:" + id, new Core("theme:" + id, null, id, name, block(s, own ? "themes." + id : "theme", problems), 4000, item));
        });
        for (BossType b : plugin.bosses().all()) {
            Params p = b.core == null ? block(s, "boss", problems) : new Params(b.core, "bosses.yml, " + b.id + ", core", problems);
            read.put(b.id, new Core(b.id, b, b.theme, b.name, p, s.getDouble("boss.price"), item));
        }
        cores = Collections.unmodifiableMap(read);
    }

    private static Params block(ConfigurationSection s, String key, Problems problems) {
        return new Params(s.getConfigurationSection(key), "config.yml, cores, " + key, problems);
    }

    public Collection<Core> all() {
        return cores.values();
    }

    /** Null when there is none. "theme_ID" works too, for menus that do not like colons. */
    public Core get(String id) {
        String low = id == null ? "" : id.toLowerCase(Locale.ROOT);
        Core c = cores.get(low);
        return c != null || !low.startsWith("theme_") ? c : cores.get("theme:" + low.substring(6));
    }

    public String name(Core c) {
        return plugin.messages().raw(c.boss != null ? "core.name" : c.theme != null ? "core.name-theme" : "core.name-random", "{target}")
                .replace("{target}", c.target);
    }

    public ItemStack item(Core c, int amount) {
        ItemStack out = Loot.icon(c.item, "NETHER_STAR");
        ItemMeta meta = out.getItemMeta();
        meta.setDisplayName(Messages.format(null, name(c)));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList(c.boss != null ? "core.lore" : c.theme != null ? "core.lore-theme" : "core.lore-random")) {
            lore.add(Messages.format(null, line, "target", c.target));
        }
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, c.id);
        out.setItemMeta(meta);
        out.setAmount(amount);
        return out;
    }

    /** Id of the core this item is, or null. */
    public String of(ItemStack item) {
        ItemMeta meta = item == null || !item.hasItemMeta() ? null : item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    /** The bosses this core can call, on arenas that work; only the given arena unless it is null. */
    private Weighted<BossType> choice(Core c, String arena) {
        Weighted<BossType> out = new Weighted<>();
        for (BossType b : c.boss != null ? Collections.singleton(c.boss) : plugin.bosses().all()) {
            if (c.boss != null || c.theme == null || b.theme.equals(c.theme)) {
                for (Arena a : plugin.arenas().all()) {
                    if (a.ready() && (arena == null || a.id.equals(arena)) && a.allows(b.id)) {
                        out.add(b, c.boss != null ? 1 : b.weight);
                        break;
                    }
                }
            }
        }
        return out;
    }

    /** The player uses the core in his main hand. On his thread. @param arena only there, or null */
    void use(Player p, String arena) {
        Messages m = plugin.messages();
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - clicked.getOrDefault(id, 0L) < 500) {
            return; // both hands, a held button
        }
        clicked.put(id, now);
        Core c = cores.get(String.valueOf(of(p.getInventory().getItemInMainHand())));
        if (c == null) {
            m.send(p, "core.unknown");
            return;
        }
        int max = plugin.getConfig().getInt("cores.max-per-player");
        if (max > 0 && active.getOrDefault(id, 0) >= max) {
            m.send(p, "core.limit", "count", String.valueOf(max));
            return;
        }
        Weighted<BossType> choice = choice(c, arena);
        if (choice.isEmpty()) {
            m.send(p, "core.no-arena");
            return;
        }
        BossType boss = choice.pick(random);
        active.merge(id, 1, Integer::sum);
        claims.deposit(p, name(c), done -> {
            if (done == null) {
                release(id);
                return;
            }
            FightManager.Answer a = plugin.fights().submit(new Summon(c, boss, arena, p,
                    plugin.getConfig().getInt("cores.countdown-seconds")) {
                @Override
                public void spawned(Fight fight) {
                    release(id);
                    claims.used(done);
                }

                @Override
                public void failed(String reason) {
                    release(id);
                    claims.back(done, () -> m.send(p, "core.back", "reason", m.raw("fail." + reason, reason)));
                }
            });
            if (a == FightManager.Answer.REFUSED) {
                release(id);
                claims.back(done, () -> plugin.messages().send(p, "core.refused"));
            } else {
                plugin.messages().send(p, a == FightManager.Answer.STARTED ? "core.started" : "core.queued", "boss", boss.name,
                        "place", String.valueOf(plugin.fights().queue().size()));
            }
        });
    }

    private void release(UUID id) {
        active.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null);
    }
}
