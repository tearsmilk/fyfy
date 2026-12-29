package me.tearsmilk.relogfy.leave;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.combat.Attackers;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.util.Compat;
import me.tearsmilk.relogfy.util.Systematic;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bodies of players who left in combat.
 *
 * <p>The items stay in the player's own saved data the whole time; the body only
 * knows what to drop. When it is killed, "this player lost his items" is written to
 * the disk first and only then the items appear in the world. The body itself is never
 * saved with the chunk. So after a crash at any moment the items exist at most once.
 */
public final class Bodies implements Listener {

    private enum State { ALIVE, DEAD, GONE }

    public static final class Body {
        public final UUID owner;
        public final String name;
        final Tag tag;
        final long until;
        /** Whether the time running out kills the owner. */
        final boolean killAfter;
        final List<ItemStack> items;
        final int experience;
        final boolean keepItems;
        final LivingEntity entity;
        final Location spawned;
        public final double maxHealth;
        volatile double health;
        State state = State.ALIVE;

        Body(Player player, Tag tag, int seconds, boolean killAfter, boolean keepItems, List<ItemStack> items, LivingEntity entity) {
            this.owner = player.getUniqueId();
            this.name = player.getName();
            this.tag = tag;
            this.until = Tag.now() + seconds * 1000L;
            this.killAfter = killAfter;
            this.items = items;
            this.experience = keepItems ? 0 : Math.min(100, player.getLevel() * 7);
            this.keepItems = keepItems;
            this.entity = entity;
            this.spawned = entity.getLocation();
            this.health = entity.getHealth();
            this.maxHealth = Compat.maxHealth(entity);
        }

        /** As of the last second or hit; may be read on any thread. */
        public double health() {
            return health;
        }

        public LivingEntity entity() {
            return entity;
        }

        /** @return false when somebody else has already decided the fate of this body */
        synchronized boolean finish(State to) {
            if (state != State.ALIVE) {
                return false;
            }
            state = to;
            return true;
        }
    }

    private final RelogFyPlugin plugin;
    private final NamespacedKey mark;
    private final Map<UUID, Body> byOwner = new ConcurrentHashMap<>();
    private final Map<UUID, Body> byEntity = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> spawning = new ThreadLocal<>();

    public Bodies(RelogFyPlugin plugin) {
        this.plugin = plugin;
        this.mark = new NamespacedKey(plugin, "body");
    }

    public boolean isBody(Entity entity) {
        return entity.getPersistentDataContainer().has(mark, PersistentDataType.STRING);
    }

    public Body of(UUID owner) {
        return byOwner.get(owner);
    }

    // ------------------------------------------------------------------- spawn

    /** Leave a body in place of a quitting player. @return false when it could not be created */
    public boolean leave(Player player, Tag tag, int seconds, boolean killAfter) {
        player.closeInventory(); // the cursor and the crafting grid go back to the inventory before it is copied
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack item : player.getInventory().getContents()) {
            // a title tag of Systematic never falls: it stays in his inventory whatever happens to the body
            if (item != null && item.getType() != Material.AIR && !Compat.vanishes(item) && !Systematic.isTitleTag(item)) {
                items.add(item.clone());
            }
        }
        LivingEntity entity = spawn(player);
        if (entity == null) {
            return false;
        }
        boolean keep = Compat.keepInventory(player.getWorld()) && !plugin.settings().ignoreKeepInventory;
        Body body = new Body(player, tag, seconds, killAfter, keep, items, entity);
        byEntity.put(entity.getUniqueId(), body);
        byOwner.put(body.owner, body);
        ticket(body, true);
        name(body);
        return true;
    }

    private EntityType type(World world) {
        String wanted = plugin.settings().npcEntity;
        try {
            if (!wanted.equals("AUTO")) {
                EntityType t = EntityType.valueOf(wanted);
                if (world.getDifficulty() == Difficulty.PEACEFUL && Monster.class.isAssignableFrom(t.getEntityClass())) {
                    return EntityType.VILLAGER;
                }
                if (t.isAlive() && t.isSpawnable() && t != EntityType.ARMOR_STAND) {
                    return t;
                }
                plugin.getLogger().warning("leave.npc.entity: " + wanted + " cannot be a body");
            }
            return EntityType.valueOf("MANNEQUIN");
        } catch (IllegalArgumentException e) {
            // hostile mobs vanish at once in peaceful worlds
            return world.getDifficulty() == Difficulty.PEACEFUL ? EntityType.VILLAGER : EntityType.HUSK;
        }
    }

    private LivingEntity spawn(Player player) {
        Location at = player.getLocation();
        Entity e;
        spawning.set(true);
        try {
            e = at.getWorld().spawnEntity(at, type(at.getWorld()));
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Could not create a body: " + ex);
            return null;
        } finally {
            spawning.remove();
        }
        if (!(e instanceof LivingEntity) || !e.isValid()) {
            e.remove();
            return null;
        }
        LivingEntity body = (LivingEntity) e;
        body.setPersistent(false);
        body.getPersistentDataContainer().set(mark, PersistentDataType.STRING, player.getUniqueId().toString());
        dress(player, body);
        return body;
    }

    @SuppressWarnings("deprecation")
    private void dress(Player player, LivingEntity body) {
        Entity mount = body.getVehicle(); // a husk may come with a chicken
        if (mount != null) {
            body.leaveVehicle();
            mount.remove();
        }
        if (body instanceof Zombie) {
            ((Zombie) body).setBaby(false);
            Compat.noReinforcements(body);
        }
        if (body instanceof Mob) {
            ((Mob) body).setAware(false); // it falls and takes knockback, but does nothing on its own
        }
        body.setSilent(true);
        body.setCanPickupItems(false);
        body.setRemoveWhenFarAway(false);
        boolean mannequin = Mannequins.dress(body, player);
        PlayerInventory inv = player.getInventory();
        EntityEquipment eq = body.getEquipment();
        if (eq != null) {
            eq.clear();
            ItemStack helmet = inv.getHelmet();
            if ((helmet == null || helmet.getType() == Material.AIR) && !mannequin) {
                helmet = new ItemStack(Material.PLAYER_HEAD);
                SkullMeta meta = (SkullMeta) helmet.getItemMeta();
                meta.setOwningPlayer(player);
                helmet.setItemMeta(meta);
            }
            eq.setHelmet(helmet);
            eq.setChestplate(inv.getChestplate());
            eq.setLeggings(inv.getLeggings());
            eq.setBoots(inv.getBoots());
            eq.setItemInMainHand(inv.getItemInMainHand());
            eq.setItemInOffHand(inv.getItemInOffHand());
        }
        for (PotionEffect effect : player.getActivePotionEffects()) {
            body.addPotionEffect(effect);
        }
        double max = Compat.maxHealth(player);
        body.setMaxHealth(max);
        body.setHealth(Math.max(0.5D, Math.min(max, player.getHealth())));
        body.setFireTicks(player.getFireTicks());
        body.setNoDamageTicks(0);
    }

    /** The chunk stays loaded while the body stands in it, otherwise running away would save the owner. */
    private void ticket(Body body, boolean add) {
        World world = body.spawned.getWorld();
        int x = body.spawned.getBlockX() >> 4;
        int z = body.spawned.getBlockZ() >> 4;
        try {
            if (add) {
                world.addPluginChunkTicket(x, z, plugin);
                return;
            }
            for (Body other : byEntity.values()) {
                if (other != body && other.spawned.getWorld() == world && other.spawned.getBlockX() >> 4 == x
                        && other.spawned.getBlockZ() >> 4 == z) {
                    return; // still needed
                }
            }
            world.removePluginChunkTicket(x, z, plugin);
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Chunk ticket: " + e);
        }
    }

    private void name(Body body) {
        String name = plugin.messages().get("leave.body-name", "player", body.name,
                "time", String.valueOf(Math.max(0L, (body.until - Tag.now() + 999L) / 1000L)));
        body.entity.setCustomName(name);
        body.entity.setCustomNameVisible(!name.isEmpty());
    }

    // -------------------------------------------------------------------- time

    /** Called every second on the global thread. */
    public void tick() {
        for (Body body : new ArrayList<>(byOwner.values())) {
            if (body.until > Tag.now()) {
                plugin.sched().entity(body.entity, () -> {
                    if (body.entity.isValid()) {
                        body.health = body.entity.getHealth();
                        name(body);
                    }
                });
            } else if (body.finish(State.GONE)) {
                forget(body);
                if (body.killAfter) {
                    plugin.leaving().late(body.owner, body.name, body.tag);
                }
            }
        }
    }

    private void forget(Body body) {
        byOwner.remove(body.owner, body);
        plugin.sched().entity(body.entity, () -> {
            if (!body.entity.isDead()) { // a killed one falls over and vanishes by itself
                body.entity.remove();
            }
        });
        plugin.sched().regionLater(body.spawned, () -> {
            byEntity.remove(body.entity.getUniqueId());
            ticket(body, false);
        }, 2L);
    }

    /**
     * The owner is back.
     *
     * @return his health now, or a negative number when there is no living body
     */
    public double take(UUID owner) {
        Body body = byOwner.get(owner);
        if (body == null || !body.finish(State.GONE)) {
            return -1D;
        }
        if (plugin.sched().owns(body.entity) && body.entity.isValid()) {
            body.health = body.entity.getHealth();
        }
        double health = body.health;
        forget(body);
        return health;
    }

    /** The plugin stops: nobody is punished for that. */
    public void removeAll() {
        for (Body body : byOwner.values()) {
            if (body.finish(State.GONE) && !plugin.sched().isFolia()) {
                body.entity.remove(); // on Folia it is not saved anyway
                ticket(body, false);
            }
        }
        byOwner.clear();
        byEntity.clear();
    }

    // ------------------------------------------------------------------ damage

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageEvent event) {
        Body body = byEntity.get(event.getEntity().getUniqueId());
        if (body == null) {
            return;
        }
        if (body.state != State.ALIVE || plugin.settings().npcOnlyPlayers && plugin.attackers().of(event) == null
                && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        Body body = byEntity.get(event.getEntity().getUniqueId());
        if (body == null) {
            return;
        }
        body.health = Math.max(0D, body.entity.getHealth() - event.getFinalDamage());
        Attackers.Source source = event instanceof EntityDamageByEntityEvent ? plugin.attackers().of(event) : null;
        if (source != null) {
            plugin.sched().run(source.player, () -> plugin.combat().tag(source.player, body.owner, body.name, source.cause, 0));
        }
    }

    /**
     * After everybody else: Systematic drops the pebbles of a player who quits by itself, at a time of its own choice. When
     * they have left his inventory, the body must not drop them a second time; when they are still there, it drops them.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuitDone(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Body body = byOwner.get(player.getUniqueId());
        if (body == null) {
            return;
        }
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() != Material.AIR && Systematic.isPebble(item)) {
                left.add(item.clone());
            }
        }
        synchronized (body) {
            if (body.state == State.ALIVE) {
                List<ItemStack> now = Systematic.drops(body.items, Systematic::isTitleTag, Systematic::isPebble, left);
                body.items.clear();
                body.items.addAll(now);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        if (!isBody(event.getEntity())) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        Body body = byEntity.get(event.getEntity().getUniqueId());
        if (body == null) {
            return; // left over from something: it owns nothing
        }
        Player killer = event.getEntity().getKiller();
        synchronized (body) {
            if (body.state != State.ALIVE) {
                return;
            }
            if (!plugin.pending().put(body.owner, body.keepItems ? Pending.Kind.DIED : Pending.Kind.LOST_ITEMS)) {
                body.state = State.GONE; // not written: dropping now could double the items
                forget(body);
                return;
            }
            body.state = State.DEAD;
        }
        Location at = event.getEntity().getLocation();
        if (!body.keepItems) {
            List<ItemStack> drops;
            synchronized (body) {
                drops = new ArrayList<>(body.items);
            }
            for (ItemStack item : drops) {
                at.getWorld().dropItemNaturally(at, item);
            }
            event.setDroppedExp(body.experience);
        }
        forget(body);
        UUID killerId = killer != null ? killer.getUniqueId() : body.tag.opponent();
        String killerName = killer != null ? killer.getName() : body.tag.opponentName();
        plugin.leaving().announce("leave.body-killed", body.name,
                killerName == null ? plugin.messages().plain("display.no-opponent") : killerName, 0);
        plugin.kills().count(body.owner, body.name, killerId, killerName, true, at);
    }

    // ---------------------------------------------------- things bodies never do

    /** The totem in its hand is a copy: it would be a free second life, and the real one would still drop. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent event) {
        if (isBody(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Region plugins that forbid mobs must not save a runaway. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(CreatureSpawnEvent event) {
        if (spawning.get() != null) {
            event.setCancelled(false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(EntityCombustEvent event) {
        if (event.getClass() == EntityCombustEvent.class && isBody(event.getEntity())) {
            event.setCancelled(true); // sunlight
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (isBody(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (isBody(event.getEntity()) || event.getTarget() != null && byEntity.containsKey(event.getTarget().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(EntityPortalEvent event) {
        if (isBody(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** A friend could carry the body away in a boat. */
    @EventHandler(ignoreCancelled = true)
    public void onEnter(VehicleEnterEvent event) {
        if (isBody(event.getEntered())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (byEntity.containsKey(event.getRightClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        if (byEntity.containsKey(event.getRightClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }
}
