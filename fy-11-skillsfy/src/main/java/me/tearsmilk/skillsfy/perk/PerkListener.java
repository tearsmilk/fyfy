package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Mix;
import me.tearsmilk.skillsfy.perk.Effect.Hook;
import me.tearsmilk.skillsfy.perk.Effect.Live;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Turns the events of the game into calls of the effects. */
final class PerkListener implements Listener {

    private final PerkModule perks;
    /** Who put something into a brewing stand last. */
    private final Map<String, UUID> brewers = new ConcurrentHashMap<>();

    PerkListener(PerkModule perks) {
        this.perks = perks;
    }

    // ---------------------------------------------------------------- coming and going

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        perks.join(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        perks.leave(e.getPlayer());
    }

    // ---------------------------------------------------------------- blocks

    /** A plant that gives a harvest now. Reeds and the like also have an age, but it says something else. */
    static boolean ripe(Block b) {
        return PerkModule.SEEDS.containsKey(b.getType().name()) && b.getBlockData() instanceof Ageable
                && ((Ageable) b.getBlockData()).getAge() == ((Ageable) b.getBlockData()).getMaximumAge();
    }

    private boolean natural(Block b) {
        return PerkModule.SEEDS.containsKey(b.getType().name()) ? ripe(b) : !perks.plugin().engine().placed(b);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakExp(BlockBreakEvent e) {
        if (e.getExpToDrop() > 0 && natural(e.getBlock())) {
            e.setExpToDrop(exp(e.getPlayer(), new Act(e.getPlayer()).block(e.getBlock(), e.getBlock().getType()), "block", e.getExpToDrop()));
        }
    }

    private int exp(Player p, Act a, String from, int amount) {
        double more = 0;
        for (Live l : perks.at(p, Hook.EXP)) {
            more += l.on(p, a) ? l.effect.exp(l, a, from) : 0;
        }
        return more == 0 ? amount : Mix.times(Mix.more(amount, more) * 100, Math.random());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        perks.state(p).broken = e.getBlock().getType();
        Live[] all = perks.at(p, Hook.BREAK);
        if (all.length == 0) {
            return;
        }
        Act a = new Act(p).block(e.getBlock(), e.getBlock().getType());
        Effect.Breaking b = new Effect.Breaking();
        b.natural = natural(e.getBlock());
        b.drops = e.isDropItems() && perks.tileDrops(p.getWorld());
        for (Live l : all) {
            if (l.on(p, a)) {
                l.effect.onBreak(l, a, e, b);
            }
        }
        if (!b.extra.isEmpty()) {
            perks.extra(p, a, e.getBlock(), e.getBlock().getBlockData(), b.extra);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        if (e.getItems().isEmpty()) {
            return;
        }
        String key = PerkModule.key(e.getBlock().getLocation());
        State s = perks.state(p);
        if (Boolean.FALSE.equals(s.replant.get(key))) { // the seed that goes back into the earth
            Material seed = PerkModule.SEEDS.get(e.getBlockState().getType().name());
            for (Iterator<Item> i = e.getItems().iterator(); i.hasNext();) {
                Item item = i.next();
                ItemStack stack = item.getItemStack();
                if (stack.getType() == seed) {
                    if (stack.getAmount() > 1) {
                        stack.setAmount(stack.getAmount() - 1);
                        item.setItemStack(stack);
                    } else {
                        i.remove();
                    }
                    s.replant.put(key, true);
                    break;
                }
            }
        }
        if (perks.at(p, Hook.DROPS).length == 0) {
            return;
        }
        Act a = new Act(p).block(e.getBlock(), e.getBlockState().getType());
        if (perks.smelts(p, a)) {
            for (Item item : e.getItems()) {
                ItemStack out = perks.smelted(item.getItemStack());
                if (out != null) {
                    item.setItemStack(out);
                }
            }
        }
        if (perks.magnet(p, a)) {
            for (Iterator<Item> i = e.getItems().iterator(); i.hasNext();) {
                Item item = i.next();
                Map<Integer, ItemStack> rest = p.getInventory().addItem(item.getItemStack().clone());
                if (rest.isEmpty()) {
                    i.remove();
                } else {
                    item.setItemStack(rest.values().iterator().next());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWear(PlayerItemDamageEvent e) {
        Player p = e.getPlayer();
        Live[] all = perks.at(p, Hook.WEAR);
        if (all.length == 0) {
            return;
        }
        Act a = new Act(p);
        a.tool = e.getItem();
        a.material = perks.state(p).broken;
        for (Live l : all) {
            if (l.on(p, a) && a.roll(l.v(((BlockEffects.KeepTool) l.effect).chance))) {
                e.setCancelled(true);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- fighting

    private static LivingEntity attacker(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent)) {
            return null;
        }
        Entity d = ((EntityDamageByEntityEvent) e).getDamager();
        if (d instanceof Projectile && ((Projectile) d).getShooter() instanceof LivingEntity) {
            d = (Entity) ((Projectile) d).getShooter();
        }
        return d instanceof LivingEntity && d != e.getEntity() ? (LivingEntity) d : null;
    }

    /** null when this is no blow or shot of a player */
    private Act blow(EntityDamageEvent e) {
        LivingEntity by = attacker(e);
        if (!(by instanceof Player) || !(e.getEntity() instanceof LivingEntity) || perks.own() || !perks.plugin().sched().owns(by)) {
            return null;
        }
        boolean shot = ((EntityDamageByEntityEvent) e).getDamager() instanceof AbstractArrow;
        if (!shot && e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || e.getEntity().getType().name().equals("ARMOR_STAND")) {
            return null;
        }
        Act a = new Act((Player) by).target((LivingEntity) e.getEntity(), perks.pvp());
        a.shot = shot;
        a.cause = e.getCause().name();
        if (shot && !a.tool.getType().name().endsWith("BOW") && !a.tool.getType().name().equals("TRIDENT")) {
            a.tool = null; // he holds something else by now: a sword does not make arrows stronger
        }
        return a;
    }

    private Act wounded(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            return null;
        }
        Act a = new Act((Player) e.getEntity());
        a.cause = e.getCause().name();
        LivingEntity by = attacker(e);
        return by == null ? a : a.target(by, perks.pvp());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Act a = e.getDamage() > 0 ? blow(e) : null;
        if (a != null) {
            double more = 0;
            for (Live l : perks.at(a.player, Hook.STRIKE)) {
                more += l.on(a.player, a) ? l.effect.strike(l, a) : 0;
            }
            if (more != 0) {
                e.setDamage(Mix.more(e.getDamage(), more));
            }
        }
        Act w = wounded(e);
        if (w == null || e.getCause() == EntityDamageEvent.DamageCause.VOID || e.getCause() == EntityDamageEvent.DamageCause.SUICIDE) {
            return;
        }
        double less = 0;
        boolean fall = e.getCause() == EntityDamageEvent.DamageCause.FALL;
        for (Live l : perks.at(w.player, Hook.HURT)) {
            if (!l.on(w.player, w)) {
                continue;
            }
            double v = l.effect.hurt(l, w);
            if (v >= 1000) {
                e.setCancelled(true);
                Location at = w.player.getLocation().add(0, 1, 0);
                at.getWorld().spawnParticle(Particle.CLOUD, at, 6, 0.3, 0.4, 0.3, 0.03);
                Compat.sound(at, "entity.player.attack.sweep", 0.4f, 1.8f);
                return;
            }
            less = perks.guard(less, v, fall);
        }
        if (less >= 100) {
            e.setCancelled(true);
        } else if (less > 0) {
            e.setDamage(e.getDamage() * (1 - less / 100));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeadly(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player) || e.getFinalDamage() < ((Player) e.getEntity()).getHealth()
                || e.getCause().name().matches("VOID|SUICIDE|KILL|WORLD_BORDER")) {
            return;
        }
        Act a = wounded(e);
        if (a.tool.getType() == Material.TOTEM_OF_UNDYING || a.player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) {
            return; // the totem does it
        }
        for (Live l : perks.at(a.player, Hook.DEATH)) {
            if (l.on(a.player, a) && l.effect.death(l, a)) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageEvent e) {
        double damage = e.getFinalDamage();
        if (!(damage > 0)) {
            return;
        }
        Act a = blow(e);
        if (a != null) {
            perks.state(a.player).broken = null;
            for (Live l : perks.at(a.player, Hook.HIT)) {
                if (l.on(a.player, a)) {
                    l.effect.hit(l, a, damage);
                }
            }
        }
        Act w = perks.own() ? null : wounded(e);
        if (w != null && w.target != null && perks.plugin().sched().owns(w.target)) {
            for (Live l : perks.at(w.player, Hook.WOUND)) {
                if (l.on(w.player, w)) {
                    l.effect.wound(l, w, damage);
                }
            }
        }
    }

    /** Paper lets other plugins keep a creature alive. */
    private static boolean kept(EntityDeathEvent e) {
        return e instanceof Cancellable && ((Cancellable) e).isCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKill(EntityDeathEvent e) {
        Player p = e.getEntity().getKiller();
        if (kept(e) || p == null || p == e.getEntity() || !perks.plugin().sched().owns(p)) {
            return;
        }
        Act a = new Act(p).target(e.getEntity(), perks.pvp());
        a.shot = e.getEntity().getLastDamageCause() != null && e.getEntity().getLastDamageCause().getCause() == EntityDamageEvent.DamageCause.PROJECTILE;
        boolean farmed = perks.plugin().engine().farmed(e.getEntity());
        if (!(e instanceof PlayerDeathEvent) && e.getDroppedExp() > 0 && !farmed) {
            e.setDroppedExp(exp(p, a, "mob", e.getDroppedExp()));
        }
        for (Live l : perks.at(p, Hook.KILL)) {
            if (l.on(p, a)) {
                l.effect.kill(l, a, e, farmed);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoot(EntityDeathEvent e) {
        Player p = e.getEntity().getKiller();
        if (kept(e) || p == null || p.isDead() || e instanceof PlayerDeathEvent || !perks.plugin().sched().owns(p) || !perks.magnet(p, new Act(p).target(e.getEntity(), 1))) {
            return;
        }
        List<ItemStack> rest = new ArrayList<>();
        for (ItemStack i : e.getDrops()) {
            if (i != null && !i.getType().isAir()) {
                rest.addAll(p.getInventory().addItem(i.clone()).values());
            }
        }
        e.getDrops().clear();
        e.getDrops().addAll(rest);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            return;
        }
        Player p = (Player) e.getEntity();
        Live[] all = perks.at(p, Hook.SHOOT);
        Act a = all.length == 0 ? null : new Act(p);
        for (Live l : all) {
            a.tool = e.getBow();
            if (l.on(p, a)) {
                l.effect.shoot(l, a, e);
            }
        }
    }

    // ---------------------------------------------------------------- gestures

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() == Action.PHYSICAL || e.useItemInHand() == Event.Result.DENY || perks.set(p).active.isEmpty()) {
            return;
        }
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (right && e.getAction() == Action.RIGHT_CLICK_BLOCK && !p.isSneaking() && e.getClickedBlock().getType().isInteractable()) {
            return;
        }
        String gesture = right ? p.isSneaking() ? "sneak-use" : "use" : p.isSneaking() ? "sneak-attack" : null;
        if (gesture != null && perks.gesture(p, gesture, e.getItem()) && right) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (!perks.set(p).active.isEmpty() && perks.gesture(p, p.isSneaking() ? "sneak-swap" : "swap", p.getInventory().getItemInMainHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDoubleJump(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        State s = perks.state(p);
        if (!s.flight || !e.isFlying() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        e.setCancelled(true);
        perks.flight(p, s, false);
        p.setFlying(false);
        perks.gesture(p, "double-jump", p.getInventory().getItemInMainHand());
    }

    /** The right to fly also takes away the damage of a fall, so it ends as soon as he really falls. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFall(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (p.getFallDistance() > 1.5f) {
            State s = perks.state(p);
            if (s.flight) {
                perks.flight(p, s, false);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent e) {
        perks.state(e.getPlayer()).flight = false; // the game sets the right to fly itself
    }

    // ---------------------------------------------------------------- water, animals, food

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        Act a = new Act(p);
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            e.setExpToDrop(exp(p, a, "fish", e.getExpToDrop()));
        }
        double faster = 0;
        for (Live l : perks.at(p, Hook.FISH)) {
            if (!l.on(p, a)) {
                continue;
            }
            if (l.effect instanceof BlockEffects.Bite) {
                faster += l.v(((BlockEffects.Bite) l.effect).percent);
            } else {
                l.effect.fish(l, a, e);
            }
        }
        if (e.getState() == PlayerFishEvent.State.FISHING && faster > 0) {
            double k = 1 - Math.min(80, faster) / 100;
            int min = (int) Math.max(20, e.getHook().getMinWaitTime() * k);
            int max = (int) Math.max(min + 20, e.getHook().getMaxWaitTime() * k);
            e.getHook().setMinWaitTime(min);
            e.getHook().setMaxWaitTime(max);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (!(e.getBreeder() instanceof Player) || !(e.getEntity() instanceof Animals) || !perks.plugin().sched().owns(e.getBreeder())) {
            return;
        }
        Player p = (Player) e.getBreeder();
        Act a = new Act(p).target(e.getEntity(), 1);
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (l.effect instanceof WorldEffects.Twins && l.on(p, a) && a.roll(l.v(((WorldEffects.Twins) l.effect).chance))) {
                Location at = e.getMother().getLocation();
                Entity child = at.getWorld().spawnEntity(at, e.getEntity().getType());
                if (child instanceof Animals) {
                    ((Animals) child).setBaby();
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEat(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player) || e.getItem() == null || e.getFoodLevel() <= e.getEntity().getFoodLevel()) {
            return;
        }
        Player p = (Player) e.getEntity();
        double food = 0;
        double saturation = 0;
        Act a = new Act(p);
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (l.effect instanceof BodyEffects.Food && l.on(p, a)) {
                food += l.v(((BodyEffects.Food) l.effect).food);
                saturation += l.v(((BodyEffects.Food) l.effect).saturation);
            }
        }
        if (food > 0) {
            e.setFoodLevel(Math.min(20, e.getFoodLevel() + (int) Math.round(food)));
        }
        if (saturation > 0) {
            float more = (float) saturation;
            perks.plugin().sched().entity(p, () -> p.setSaturation(Math.min(p.getFoodLevel(), p.getSaturation() + more)));
        }
    }

    // ---------------------------------------------------------------- potions

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrink(EntityPotionEffectEvent e) {
        if (!(e.getEntity() instanceof Player) || e.getCause() != EntityPotionEffectEvent.Cause.POTION_DRINK || e.getNewEffect() == null
                || BodyEffects.bad(e.getNewEffect().getType()) || e.getNewEffect().getType().isInstant()) {
            return;
        }
        Player p = (Player) e.getEntity();
        PotionEffect n = e.getNewEffect();
        double longer = 0;
        Act a = new Act(p);
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (!l.on(p, a)) {
                continue;
            }
            if (l.effect instanceof WorldEffects.PotionTime) {
                longer += l.v(((WorldEffects.PotionTime) l.effect).percent);
            } else if (l.effect instanceof WorldEffects.PotionShare) {
                WorldEffects.PotionShare s = (WorldEffects.PotionShare) l.effect;
                double r = Math.min(16, l.v(s.radius));
                int time = (int) Math.min(n.getDuration(), n.getDuration() * l.v(s.percent) / 100);
                for (Entity o : p.getNearbyEntities(r, r, r)) {
                    if (o instanceof Player && time > 20 && perks.plugin().sched().owns(o) && perks.plugin().engine().allowed((Player) o)) {
                        PotionEffect now = ((Player) o).getPotionEffect(n.getType());
                        if (now == null || now.getAmplifier() < n.getAmplifier() || now.getAmplifier() == n.getAmplifier() && now.getDuration() < time) {
                            ((Player) o).addPotionEffect(new PotionEffect(n.getType(), time, n.getAmplifier(), true, false, true));
                        }
                    }
                }
            }
        }
        if (longer > 0) {
            e.setCancelled(true);
            p.addPotionEffect(new PotionEffect(n.getType(), (int) Math.min(20 * 3600, Mix.more(n.getDuration(), longer)), n.getAmplifier(), n.isAmbient(), n.hasParticles(), n.hasIcon()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStand(InventoryClickEvent e) {
        if (e.getInventory() instanceof BrewerInventory && e.getInventory().getLocation() != null && perks.set((Player) e.getWhoClicked()).has(Hook.OTHER)) {
            if (brewers.size() > 5000) {
                brewers.clear();
            }
            brewers.put(PerkModule.key(e.getInventory().getLocation()), e.getWhoClicked().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        UUID id = brewers.get(PerkModule.key(e.getBlock().getLocation()));
        Player p = id == null ? null : org.bukkit.Bukkit.getPlayer(id);
        ItemStack used = e.getContents().getIngredient();
        if (p == null || used == null || !perks.plugin().sched().owns(p)) {
            return;
        }
        ItemStack one = used.clone();
        one.setAmount(1);
        Act a = new Act(p);
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (l.effect instanceof WorldEffects.Chance && l.on(p, a) && a.roll(l.v(((WorldEffects.Chance) l.effect).chance))) {
                BrewerInventory stand = e.getContents();
                int left = used.getAmount() - 1;
                perks.plugin().sched().regionLater(e.getBlock().getLocation(), () -> {
                    ItemStack now = stand.getIngredient();
                    if (left == 0 && now == null) {
                        stand.setIngredient(one);
                    } else if (now != null && now.isSimilar(one) && now.getAmount() == left) {
                        now.setAmount(left + 1);
                        stand.setIngredient(now);
                    }
                }, 1);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- enchanting

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) {
        Player p = e.getEnchanter();
        Act a = new Act(p);
        a.tool = e.getItem();
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (!l.on(p, a)) {
                continue;
            }
            if (l.effect instanceof WorldEffects.EnchantRefund && a.roll(l.v(((WorldEffects.EnchantRefund) l.effect).chance))) {
                int levels = e.whichButton() + 1;
                perks.plugin().sched().entity(p, () -> p.giveExpLevels(levels));
                perks.plugin().messages().send(p, "perk.refund", "count", String.valueOf(levels));
            } else if (l.effect instanceof WorldEffects.EnchantBonus && a.roll(l.v(((WorldEffects.EnchantBonus) l.effect).chance))) {
                for (Map.Entry<Enchantment, Integer> x : e.getEnchantsToAdd().entrySet()) {
                    if (x.getValue() < x.getKey().getMaxLevel()) { // never more than the game allows
                        x.setValue(x.getValue() + 1);
                        perks.plugin().messages().send(p, "perk.bonus-enchant");
                        break;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvil(PrepareAnvilEvent e) {
        if (e.getResult() == null || e.getResult().getType().isAir() || e.getInventory().getViewers().isEmpty() || !(e.getInventory().getViewers().get(0) instanceof Player)) {
            return;
        }
        Player p = (Player) e.getInventory().getViewers().get(0);
        double less = 0;
        Act a = new Act(p);
        for (Live l : perks.at(p, Hook.OTHER)) {
            if (l.effect instanceof WorldEffects.AnvilCost && l.on(p, a)) {
                less += l.v(((WorldEffects.AnvilCost) l.effect).percent);
            }
        }
        int cost = e.getInventory().getRepairCost();
        if (less > 0 && cost > 1) {
            e.getInventory().setRepairCost((int) Math.max(1, Math.ceil(Mix.more(cost, -Math.min(90, less)))));
        }
    }
}
