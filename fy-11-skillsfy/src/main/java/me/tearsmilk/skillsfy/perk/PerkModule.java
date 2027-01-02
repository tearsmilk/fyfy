package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.api.PerkUseEvent;
import me.tearsmilk.skillsfy.core.Module;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Mix;
import me.tearsmilk.skillsfy.util.Compat;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Perks: which a player has, taking them, using the active ones. */
public final class PerkModule implements Module {

    private final SkillsFyPlugin plugin;
    private final Attributes attributes;
    private final NamespacedKey flight;
    /** Who bleeds because of whom, and how long still. */
    final Map<String, FightEffects.Wound> wounds = new ConcurrentHashMap<>();
    private volatile Match once = Match.ANY;
    private volatile PerkBook book = new PerkBook();
    private volatile double pvp = 0.5;
    private volatile double maxGuard = 80;
    private volatile double maxEnergy = 100;
    private volatile double regen = 2;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Map<UUID, PerkSet> sets = new ConcurrentHashMap<>();
    private final Map<Material, ItemStack> smelted = new ConcurrentHashMap<>();
    /** Damage made by a perk: it must not start other perks. */
    private final ThreadLocal<Boolean> own = ThreadLocal.withInitial(() -> false);

    public PerkModule(SkillsFyPlugin plugin) {
        this.plugin = plugin;
        this.attributes = new Attributes(plugin);
        this.flight = new NamespacedKey(plugin, "double_jump");
    }

    @Override
    public void enable() {
        Bukkit.getPluginManager().registerEvents(new PerkListener(this), plugin);
        plugin.engine().multiply(this::moreXp);
        plugin.sched().globalTimer(() -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(p, () -> tick(p));
            }
        }, 20);
        plugin.sched().globalTimer(() -> {
            long old = System.currentTimeMillis() - 3_600_000L;
            wounds.clear(); // of creatures that are gone; a running one goes on by itself
            states.entrySet().removeIf(e -> e.getValue().seen < old && Bukkit.getPlayer(e.getKey()) == null);
        }, 20L * 600);
        for (Iterator<Recipe> i = Bukkit.recipeIterator(); i.hasNext();) {
            Recipe r = i.next();
            if (r instanceof FurnaceRecipe) {
                smelted.putIfAbsent(((FurnaceRecipe) r).getInput().getType(), r.getResult());
            }
        }
    }

    @Override
    public void reload(Problems problems) {
        ConfigurationSection groups = plugin.read("skills.yml").getConfigurationSection("groups");
        Map<String, List<String>> lists = new HashMap<>();
        if (groups != null) {
            groups.getKeys(false).forEach(k -> lists.put(k.toLowerCase(Locale.ROOT), groups.getStringList(k)));
        }
        YamlConfiguration file = plugin.read("perks.yml");
        book = PerkBook.read(file, lists, id -> plugin.engine().skill(id) != null, problems);
        pvp = Math.max(0, plugin.getConfig().getDouble("perks.pvp"));
        maxGuard = Math.max(0, Math.min(100, plugin.getConfig().getDouble("perks.max-guard")));
        try {
            once = Match.parse(plugin.getConfig().getStringList("perks.never-double"), Collections.emptyMap());
        } catch (IllegalArgumentException e) {
            problems.add("config.yml: perks.never-double", e.getMessage());
        }
        maxEnergy = Math.max(1, plugin.getConfig().getDouble("perks.energy.max"));
        regen = Math.max(0, plugin.getConfig().getDouble("perks.energy.per-second"));
    }

    @Override
    public void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                leave(p);
            } catch (RuntimeException e) {
                // Folia, stopping: his region is not ours. The modifiers are replaced when he comes back.
            }
        }
    }

    SkillsFyPlugin plugin() {
        return plugin;
    }

    // ---------------------------------------------------------------- for the menus and commands

    public PerkBook book() {
        return book;
    }

    /** Points paid for the perks of a skill, null = of all skills. */
    public int spent(Data data, String skill) {
        int sum = 0;
        for (Map.Entry<String, Integer> e : data.spent.entrySet()) {
            Perk p = book.get(e.getKey());
            if (skill == null || p != null && p.node.skill.equals(skill)) {
                sum += Math.max(0, e.getValue());
            }
        }
        return sum;
    }

    /** Part of an edit: takes the perks away and gives all points for them back. @param skill null = all, also perks that are gone from the file */
    public int reset(Data data, String skill) {
        int back = spent(data, skill);
        java.util.function.Predicate<String> his = id -> skill == null || book.get(id) != null && book.get(id).node.skill.equals(skill);
        data.perks.keySet().removeIf(his);
        data.spent.keySet().removeIf(his);
        data.points += back;
        return back;
    }

    public double energy(Player p) {
        PerkSet set = set(p);
        return state(p).pool.energy(maxEnergy + set.moreEnergy, regen + set.moreRegen, System.currentTimeMillis());
    }

    public double maxEnergy(Player p) {
        return maxEnergy + set(p).moreEnergy;
    }

    /** Seconds until an active perk can be used again. */
    public double waiting(Player p, String perk) {
        return state(p).pool.wait(perk, System.currentTimeMillis()) / 1000D;
    }

    // ---------------------------------------------------------------- state

    State state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), id -> new State(maxEnergy));
    }

    PerkSet set(Player p) {
        Data data = plugin.data().get(p).view();
        PerkSet s = sets.get(p.getUniqueId());
        if (s == null || s.book != book || s.perks != data.perks && !s.perks.equals(data.perks)) {
            s = new PerkSet(this, book, data);
            sets.put(p.getUniqueId(), s);
        }
        s.perks = data.perks;
        return s;
    }

    /** The perks that work at this moment. Empty where skills are switched off. */
    Effect.Live[] at(Player p, Effect.Hook hook) {
        PerkSet s = set(p);
        return s.has(hook) && plugin.engine().allowed(p) ? s.at(hook) : PerkSet.NONE;
    }

    double pvp() {
        return pvp;
    }

    double guard(double before, double percent, boolean fall) {
        return Mix.protect(before, percent, fall ? 100 : maxGuard);
    }

    boolean own() {
        return own.get();
    }

    void leave(Player p) {
        State s = state(p);
        s.seen = System.currentTimeMillis();
        attributes.clear(p, s);
        if (s.flight) {
            flight(p, s, false);
        }
        sets.remove(p.getUniqueId());
    }

    /** The right to fly for the double jump. The mark is saved with the player, so that a crash cannot leave him flying. */
    void flight(Player p, State s, boolean on) {
        s.flight = on;
        p.setAllowFlight(on);
        if (on) {
            p.getPersistentDataContainer().set(flight, PersistentDataType.BYTE, (byte) 1);
        } else {
            p.getPersistentDataContainer().remove(flight);
        }
    }

    void join(Player p) {
        if (p.getPersistentDataContainer().has(flight, PersistentDataType.BYTE)) {
            boolean free = p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR;
            flight(p, state(p), false);
            p.setAllowFlight(free);
        }
        state(p).attributes.clear();
        body(p);
        attributes.welcome(p);
    }

    private void tick(Player p) {
        if (!p.isOnline() || p.isDead()) {
            return;
        }
        body(p);
        Act a = null;
        for (Effect.Live l : at(p, Effect.Hook.TICK)) {
            a = a == null ? new Act(p) : a;
            l.effect.tick(l, a, state(p));
        }
        State s = state(p);
        s.seen = System.currentTimeMillis();
        boolean jump = false;
        for (Perk perk : plugin.engine().allowed(p) ? set(p).active : Collections.<Perk>emptyList()) {
            jump |= perk.active.gesture.equals("double-jump") && s.pool.wait(perk.id(), s.seen) == 0;
        }
        if (jump && !p.getAllowFlight() && ((LivingEntity) p).isOnGround()) {
            flight(p, s, true);
        } else if (!jump && s.flight) {
            flight(p, s, false);
        }
    }

    private void body(Player p) {
        Map<String, Double> wanted = new HashMap<>();
        Act a = new Act(p);
        for (Effect.Live l : at(p, Effect.Hook.OTHER)) {
            if (l.effect instanceof BodyEffects.Attribute && l.on(p, a)) {
                BodyEffects.Attribute e = (BodyEffects.Attribute) l.effect;
                wanted.merge(e.name + (e.percent ? "%" : ""), e.amount(l), Double::sum);
            }
        }
        attributes.apply(p, state(p), wanted);
    }

    private double moreXp(Player p, String skill) {
        double more = 0;
        Act a = null;
        for (Effect.Live l : at(p, Effect.Hook.OTHER)) {
            if (l.effect instanceof BodyEffects.SkillXp && ((BodyEffects.SkillXp) l.effect).skill.test(skill.toUpperCase(Locale.ROOT))) {
                a = a == null ? new Act(p) : a;
                more += l.on(p, a) ? l.v(((BodyEffects.SkillXp) l.effect).percent) : 0;
            }
        }
        return 1 + more / 100;
    }

    // ---------------------------------------------------------------- active perks

    /** @return whether a perk waits for this gesture with this tool, also when it could not be used now */
    boolean gesture(Player p, String gesture, ItemStack tool) {
        if (!plugin.data().get(p).view().setting("gestures", true) || !plugin.engine().allowed(p)) {
            return false;
        }
        String name = tool == null ? "AIR" : tool.getType().name();
        long now = System.currentTimeMillis();
        State s = state(p);
        Perk waiting = null;
        List<Perk> all = new ArrayList<>(set(p).active);
        Collections.reverse(all); // the later one in the file is the stronger one
        for (Perk perk : all) {
            if (!perk.active.gesture.equals(gesture) || !perk.active.tool.test(name)) {
                continue;
            }
            if (s.pool.wait(perk.id(), now) == 0) {
                use(p, perk, s, now);
                return true;
            }
            waiting = waiting == null ? perk : waiting;
        }
        if (waiting != null && s.pool.left(waiting.id(), now) == 0) {
            Compat.actionBar(p, plugin.messages().line(p, "perk.waiting", "perk", waiting.name,
                    "time", String.valueOf((long) Math.ceil(s.pool.wait(waiting.id(), now) / 1000D))));
        }
        return waiting != null;
    }

    private void use(Player p, Perk perk, State s, long now) {
        PerkSet set = set(p);
        int level = Math.min(perk.node.max, set.perks.getOrDefault(perk.id(), 0));
        double energy = perk.active.energy.at(level, perk.node.max);
        double max = maxEnergy + set.moreEnergy;
        double have = s.pool.energy(max, regen + set.moreRegen, now);
        if (have + 1e-9 < energy) {
            Compat.actionBar(p, plugin.messages().line(p, "perk.no-energy", "perk", perk.name, "need", String.valueOf((long) Math.ceil(energy)), "have", String.valueOf((long) have)));
            return;
        }
        PerkUseEvent event = new PerkUseEvent(p, perk.id(), level);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || !s.pool.spend(energy, max, regen + set.moreRegen, now)) {
            return;
        }
        double time = perk.active.time.at(level, perk.node.max);
        s.pool.cooldown(perk.id(), (long) ((perk.active.cooldown.at(level, perk.node.max) + time) * 1000), now);
        if (time > 0) {
            s.pool.run(perk.id(), (long) (time * 1000), now);
            plugin.sched().entityLater(p, () -> {
                if (p.isOnline()) {
                    body(p);
                    Compat.actionBar(p, plugin.messages().line(p, "perk.over", "perk", perk.name));
                }
            }, (long) (time * 20) + 1);
        }
        body(p);
        Compat.actionBar(p, plugin.messages().line(p, time > 0 ? "perk.started" : "perk.used", "perk", perk.name, "time", me.tearsmilk.skillsfy.logic.Scale.text(time)));
        if (plugin.data().get(p).view().setting("sounds", true)) {
            Compat.sound(p.getLocation(), "block.beacon.power_select", 0.5f, 1.8f);
        }
        Act a = new Act(p);
        for (Effect.Live l : set.at(Effect.Hook.USE)) {
            if (l.perk == perk && l.effect.fits(a)) {
                l.effect.use(l, a);
            }
        }
    }

    // ---------------------------------------------------------------- helpers for the effects

    private static Method minHeight;

    /** The lowest block of a world, 0 before 1.18. */
    int floor(World w) {
        try {
            if (minHeight == null) {
                minHeight = World.class.getMethod("getMinHeight");
            }
            return (Integer) minHeight.invoke(w);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** Damage by a perk. The target must belong to this thread. @return whether it hurt */
    boolean damage(LivingEntity target, Player by, double amount) {
        if (!(amount > 0) || target.isDead() || !target.isValid() || !plugin.sched().owns(by)) {
            return false;
        }
        int pause = target.getNoDamageTicks();
        double before = target.getHealth();
        Vector fly = target.getVelocity();
        own.set(true);
        try {
            target.setNoDamageTicks(0);
            target.damage(amount, by);
        } finally {
            own.set(false);
        }
        if (target.isValid()) {
            target.setNoDamageTicks(Math.max(pause, 0));
            target.setVelocity(fly);
        }
        return target.isDead() || target.getHealth() < before;
    }

    /** Things so rare that no perk doubles them. */
    boolean doubles(ItemStack item) {
        return !once.test(item.getType().name());
    }

    /** Into the inventory, the rest to his feet. */
    void give(Player p, ItemStack item) {
        p.getInventory().addItem(item).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
    }

    String name(ItemStack item) {
        String n = item.hasItemMeta() && item.getItemMeta().hasDisplayName() ? item.getItemMeta().getDisplayName()
                : item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return item.getAmount() > 1 ? n + " x" + item.getAmount() : n;
    }

    /** What a furnace makes of it, or null. */
    ItemStack smelted(ItemStack item) {
        ItemStack r = item.hasItemMeta() ? null : smelted.get(item.getType());
        if (r == null) {
            return null;
        }
        r = r.clone();
        r.setAmount(item.getAmount() * r.getAmount());
        return r.getAmount() > r.getMaxStackSize() ? null : r;
    }

    boolean smelts(Player p, Act a) {
        if (a.tool != null && a.tool.containsEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH)) {
            return false;
        }
        for (Effect.Live l : at(p, Effect.Hook.DROPS)) {
            if (l.effect instanceof BlockEffects.Smelt && l.on(p, a) && a.roll(l.v(((BlockEffects.Smelt) l.effect).chance))) {
                return true;
            }
        }
        return false;
    }

    boolean magnet(Player p, Act a) {
        for (Effect.Live l : at(p, Effect.Hook.DROPS)) {
            if (l.effect instanceof BlockEffects.Magnet && l.on(p, a)) {
                return true;
            }
        }
        return false;
    }

    /** Additional drops of a block, a tick later, when it is really gone. */
    void extra(Player p, Act a, Block block, BlockData was, Collection<ItemStack> items) {
        Location at = block.getLocation().add(0.5, 0.3, 0.5);
        boolean smelt = smelts(p, a);
        boolean magnet = magnet(p, a);
        plugin.sched().entity(p, () -> {
            if (plugin.sched().owns(at) && block.getBlockData().equals(was)) {
                return; // it was only a question of another plugin, or something kept the block
            }
            for (ItemStack i : items) {
                ItemStack out = smelt && smelted(i) != null ? smelted(i) : i;
                if (magnet || !plugin.sched().owns(at)) {
                    give(p, out);
                } else {
                    at.getWorld().dropItemNaturally(at, out);
                }
            }
        });
    }

    boolean tileDrops(World w) {
        return !Boolean.FALSE.equals(w.getGameRuleValue(GameRule.DO_TILE_DROPS));
    }

    // ---------------------------------------------------------------- breaking more

    /** The next tick, each one as if he had broken it himself. */
    void breakMore(Player p, Block first, List<Block> blocks) {
        if (blocks.isEmpty()) {
            return;
        }
        List<Material> was = new ArrayList<>();
        blocks.forEach(b -> was.add(b.getType()));
        Material tool = p.getInventory().getItemInMainHand().getType();
        BlockData firstWas = first.getBlockData();
        plugin.sched().entity(p, () -> plugin.engine().extra(() -> {
            if (!plugin.sched().owns(first.getLocation()) || first.getBlockData().equals(firstWas)) {
                return;
            }
            for (int i = 0; i < blocks.size(); i++) {
                Block b = blocks.get(i);
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (!p.isOnline() || p.isDead() || hand.getType() != tool || worn(hand)) {
                    return;
                }
                if (plugin.sched().owns(b.getLocation()) && b.getType() == was.get(i)) {
                    Breaker.breakBlock(p, b);
                }
            }
        }));
    }

    /** One more block and it would be gone. */
    private static boolean worn(ItemStack tool) {
        return tool.getType().getMaxDurability() > 0 && tool.hasItemMeta() && !tool.getItemMeta().isUnbreakable()
                && ((Damageable) tool.getItemMeta()).getDamage() >= tool.getType().getMaxDurability() - 1;
    }

    // ---------------------------------------------------------------- planting again

    static final Map<String, Material> SEEDS = new HashMap<>();

    static {
        SEEDS.put("WHEAT", Material.WHEAT_SEEDS);
        SEEDS.put("CARROTS", Material.CARROT);
        SEEDS.put("POTATOES", Material.POTATO);
        SEEDS.put("BEETROOTS", Material.BEETROOT_SEEDS);
        SEEDS.put("NETHER_WART", Material.NETHER_WART);
        SEEDS.put("COCOA", Material.COCOA_BEANS);
    }

    static String key(Location at) {
        return at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
    }

    /** The seed is taken from the harvest, else from the inventory; without a seed nothing grows. */
    void replant(Player p, Block b) {
        Material seed = SEEDS.get(b.getType().name());
        if (seed == null) {
            return;
        }
        Ageable young = (Ageable) b.getBlockData().clone();
        young.setAge(0);
        String key = key(b.getLocation());
        State s = state(p);
        s.replant.put(key, false);
        plugin.sched().entity(p, () -> {
            boolean paid = Boolean.TRUE.equals(s.replant.remove(key));
            if (!plugin.sched().owns(b.getLocation()) || !b.getType().isAir() || !holds(b, young)) {
                if (paid) {
                    give(p, new ItemStack(seed));
                }
                return;
            }
            if (!paid) {
                if (!p.getInventory().containsAtLeast(new ItemStack(seed), 1) || !p.getInventory().removeItem(new ItemStack(seed)).isEmpty()) {
                    return;
                }
            }
            b.setBlockData(young);
        });
    }

    private static boolean holds(Block b, BlockData plant) {
        if (plant instanceof org.bukkit.block.data.type.Cocoa) {
            return b.getRelative(((org.bukkit.block.data.type.Cocoa) plant).getFacing()).getType().name().contains("JUNGLE");
        }
        return b.getRelative(BlockFace.DOWN).getType() == (plant.getMaterial() == Material.NETHER_WART ? Material.SOUL_SAND : Material.FARMLAND);
    }
}
