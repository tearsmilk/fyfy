package me.tearsmilk.trophyfy.hunt;

import me.tearsmilk.trophyfy.config.Messages;
import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.economy.EconomyService;
import me.tearsmilk.trophyfy.region.RegionService;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import me.tearsmilk.trophyfy.scheduler.TrophyTask;
import me.tearsmilk.trophyfy.stats.PlayerStats;
import me.tearsmilk.trophyfy.stats.StatsManager;
import me.tearsmilk.trophyfy.trophy.TrophyItemFactory;
import me.tearsmilk.trophyfy.util.Notify;
import me.tearsmilk.trophyfy.util.Times;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Entity;
import org.bukkit.World;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Orchestrates the whole trophy hunt: bearers, income, kills, rounds. */
public final class HuntManager {

    private final Plugin plugin;
    private final NamespacedKey glowKey;
    private final SchedulerAdapter scheduler;
    private final Notify notify;
    private final EconomyService economy;
    private final StatsManager stats;
    private final EligibilityService eligibility;
    private final TrophyItemFactory trophyItems;
    private final RegionService region;

    private volatile TrophyConfig config;
    private volatile Messages messages;

    private final Map<UUID, TrophyBearer> bearers = new ConcurrentHashMap<>();
    private volatile boolean running;
    private TrophyTask incomeTask;
    private TrophyTask groundTask;
    private volatile long roundEndMillis;
    private volatile long nextFillAllowedMillis;

    // Item mode. Only the trophies of the hunt that runs now are alive; every other one is a leftover and is removed.
    private final Set<String> live = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Lying> ground = new ConcurrentHashMap<>();
    private final Map<String, Carried> carried = new ConcurrentHashMap<>();
    private volatile int payout; // counts the income ticks
    private final Map<String, UUID> wonBy = new ConcurrentHashMap<>(); // trophy id -> who killed its bearer
    private volatile boolean refill; // a trophy was lost or taken away, a new one is due

    /** When a trophy was last seen in the hands of a player. */
    private static final class Carried {
        final int payout;
        final long at = System.currentTimeMillis();

        Carried(int payout) {
            this.payout = payout;
        }
    }

    /** A trophy lying in the world. */
    private static final class Lying {
        final String id;
        volatile Item item;
        volatile Location at;
        volatile int missing;

        Lying(String id, Item item) {
            this.id = id;
            this.item = item;
            this.at = item.getLocation();
        }
    }

    public HuntManager(Plugin plugin, SchedulerAdapter scheduler, Notify notify,
                       EconomyService economy, StatsManager stats, EligibilityService eligibility,
                       TrophyItemFactory trophyItems, RegionService region,
                       TrophyConfig config, Messages messages) {
        this.plugin = plugin;
        this.glowKey = new NamespacedKey(plugin, "glow");
        this.scheduler = scheduler;
        this.notify = notify;
        this.economy = economy;
        this.stats = stats;
        this.eligibility = eligibility;
        this.trophyItems = trophyItems;
        this.region = region;
        this.config = config;
        this.messages = messages;
    }

    public boolean itemMode() {
        return config.trophyMode == TrophyConfig.TrophyMode.ITEM;
    }

    // ---- lifecycle ---------------------------------------------------------

    public boolean isRunning() {
        return running;
    }

    public int enoughEligible() {
        return eligibility.eligiblePlayers().size();
    }

    /** Start a hunt. @return false if already running or too few eligible players. */
    public boolean start() {
        if (running) {
            return false;
        }
        List<Player> pool = eligibility.eligiblePlayers();
        if (pool.size() < config.minPlayers) {
            return false;
        }
        running = true;
        roundEndMillis = config.roundDurationSeconds > 0
                ? System.currentTimeMillis() + config.roundDurationSeconds * 1000L
                : 0L;
        nextFillAllowedMillis = 0L;

        java.util.Collections.shuffle(pool);
        int target = targetCount();
        for (int i = 0; i < Math.min(target, pool.size()); i++) {
            assignBearer(pool.get(i));
        }
        startIncomeTask();
        broadcast(messages.line("hunt.started"));
        sweepAll(); // trophies kept from an earlier hunt
        return true;
    }

    public boolean stop() {
        if (!running) {
            return false;
        }
        running = false;
        roundEndMillis = 0L;
        if (incomeTask != null) {
            incomeTask.cancel();
            incomeTask = null;
        }
        for (UUID id : new ArrayList<>(bearers.keySet())) {
            removeBearer(id, false);
        }
        eligibility.clearCooldowns(); // it only spreads trophies within one hunt; two friends must be able to start again
        killTrophies();
        broadcast(messages.line("hunt.stopped"));
        return true;
    }

    /** Start a hunt only if auto-start is enabled and enough players are eligible. */
    public void tryAutoStart() {
        if (!running && config.autoStart && eligibility.eligiblePlayers().size() >= config.minPlayers) {
            start();
        }
    }

    private void startIncomeTask() {
        long period = config.incomeIntervalTicks();
        incomeTask = scheduler.runGlobalTimer(this::incomeTick, period, period);
        if (groundTask == null) {
            groundTask = scheduler.runGlobalTimer(this::watchGround, 20L, 20L);
        }
    }

    private int targetCount() {
        int target = config.trophies;
        if (config.trophiesPerPlayers > 0) {
            target += Bukkit.getOnlinePlayers().size() / config.trophiesPerPlayers;
        }
        return Math.min(target, config.maxTrophies);
    }

    // ---- bearers -----------------------------------------------------------

    public boolean isBearer(UUID uuid) {
        return bearers.containsKey(uuid);
    }

    public int bearerCount() {
        return bearers.size();
    }

    public List<String> bearerNames() {
        List<String> names = new ArrayList<>();
        for (TrophyBearer b : bearers.values()) {
            names.add(b.name());
        }
        return names;
    }

    /** Make a player a bearer (gives the trophy item in item mode). */
    public boolean assignBearer(Player player) {
        return assignBearer(player, itemMode());
    }

    /**
     * Register a player as a bearer. When {@code giveItem} is true and item mode
     * is on, the trophy item is placed in their inventory; otherwise they are
     * assumed to already hold it (e.g. just picked it up).
     */
    public boolean assignBearer(Player player, boolean giveItem) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        if (!eligibility.isWorldAllowed(player.getWorld().getName())
                || !config.allowGamemodes.contains(player.getGameMode())) {
            return false;
        }
        UUID uuid = player.getUniqueId();
        if (bearers.containsKey(uuid)) {
            return false;
        }
        TrophyBearer bearer = new TrophyBearer(uuid, player.getName(), System.currentTimeMillis());
        bearers.put(uuid, bearer);
        stats.get(uuid, player.getName()).addBearer();

        if (itemMode() && giveItem) {
            giveTrophyItem(player);
        }
        if (config.glow) {
            setGlow(player, true);
        }
        if (config.bossbarEnabled) {
            createBossBar(bearer, player);
        }
        if (config.announceNewBearer) {
            broadcast(messages.line("bearer.new-broadcast", "player", player.getName()));
        }
        if (config.announceTitles) {
            notify.title(player, messages.get("bearer.new-title"), messages.get("bearer.new-subtitle"));
        }
        if (config.soundEnabled) {
            notify.sound(player, config.soundNewBearer, 1f, 1f);
        }
        return true;
    }

    /** Item mode: a player picked up a trophy item and becomes its bearer. */
    public void onTrophyPickedUp(Player player) {
        if (!running || !itemMode() || player == null || bearers.containsKey(player.getUniqueId())) {
            return;
        }
        if (assignBearer(player, false)) {
            messages.send(player, "trophy.picked-up");
        }
    }

    /** Item mode: the bearer was killed by a player. The reward for stealing waits until the killer takes the trophy. */
    public void onBearerSlain(List<String> trophies, Player killer) {
        if (trophies.isEmpty()) {
            return;
        }
        if (config.killMode == TrophyConfig.KillMode.STEAL) {
            for (String id : trophies) {
                wonBy.put(id, killer.getUniqueId());
            }
            return;
        }
        payForKill(killer, config.bountyAmount, "kill.bounty-reward");
    }

    /** Item mode: this trophy went into the player's hands. */
    public void onTrophyTaken(Player player, String id) {
        seen(id);
        UUID winner = wonBy.remove(id);
        if (running && winner != null && winner.equals(player.getUniqueId())) {
            payForKill(player, config.rewardOnSteal, "kill.steal-reward");
        }
    }

    private void payForKill(Player killer, double amount, String message) {
        economy.reward(killer, amount);
        PlayerStats s = stats.get(killer.getUniqueId(), killer.getName());
        s.addSteal();
        s.addEarned(amount);
        messages.send(killer, message, "amount", economy.format(amount), "currency", economy.currencyLabel());
        if (config.soundEnabled) {
            notify.sound(killer, config.soundSteal, 1f, 1f);
        }
    }

    /** Item mode: a player no longer holds a trophy (dropped / died / logged out). */
    public void onTrophyReleased(UUID uuid) {
        removeBearer(uuid, false);
    }

    /** Remove a bearer, record their hold, and optionally re-roll a replacement. */
    public void removeBearer(UUID uuid, boolean reroll) {
        TrophyBearer bearer = bearers.remove(uuid);
        if (bearer == null) {
            return;
        }
        PlayerStats s = stats.peek(uuid);
        if (s != null) {
            s.recordHold(bearer.heldSeconds());
        }
        eligibility.markReselectCooldown(uuid);

        Player player = Bukkit.getPlayer(uuid);
        if (player != null && config.glow) {
            setGlow(player, false);
        }
        BossBar bar = bearer.bossBar();
        if (bar != null) {
            scheduler.runGlobal(bar::removeAll);
        }
        // In item mode the trophy item itself stays in play; a new one comes only for a lost one (loseTrophy).
        if (running && reroll && !itemMode()) {
            scheduleFill();
        }
    }

    private void scheduleFill() {
        nextFillAllowedMillis = System.currentTimeMillis() + config.respawnDelaySeconds * 1000L;
        scheduler.runGlobalLater(this::fillBearers, Math.max(1L, config.respawnDelaySeconds * 20L));
    }

    private void fillBearers() {
        if (!running || System.currentTimeMillis() < nextFillAllowedMillis) {
            return;
        }
        int target = targetCount();
        int guard = 0;
        while ((itemMode() ? live.size() : bearers.size()) < target && guard++ < target + 1) {
            List<Player> picked = eligibility.pickRandom(1);
            if (picked.isEmpty()) {
                break;
            }
            assignBearer(picked.get(0));
        }
        refill = itemMode() && live.size() < target; // nobody could take it yet: try again with the next payout
    }

    // ---- income tick -------------------------------------------------------

    private void incomeTick() {
        if (!running) {
            return;
        }
        if (roundEndMillis > 0 && System.currentTimeMillis() >= roundEndMillis) {
            endRound();
            return;
        }
        payout++;
        if (itemMode()) {
            scheduler.runGlobalLater(this::findHidden, 20L); // every player has been looked at by then
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            scheduler.runAtEntity(player, () -> {
                if (running && player.isOnline()) {
                    sweep(player);
                    payIncome(player);
                }
            });
        }
        if (!itemMode() || refill) {
            fillBearers(); // otherwise item mode keeps a fixed set of physical trophies
        }
    }

    /** Runs on the thread that owns the player. */
    private void payIncome(Player player) {
        TrophyBearer bearer = bearers.get(player.getUniqueId());
        if (bearer == null) {
            // Item mode: holds a trophy without being a bearer, e.g. was in creative for a while.
            if (itemMode() && !player.isDead() && playerHoldsTrophy(player)) {
                assignBearer(player, false);
            }
            return;
        }
        if (!eligibility.isWorldAllowed(player.getWorld().getName())
                || !config.allowGamemodes.contains(player.getGameMode())) {
            removeBearer(bearer.uuid(), true); // drifted into a safe/disallowed state
            return;
        }
        // Item-mode sanity: if they somehow no longer hold a trophy, release them.
        if (itemMode() && !playerHoldsTrophy(player)) {
            if (bearer.heldSeconds() >= 2) { // a new bearer gets the item a moment after the title
                onTrophyReleased(bearer.uuid());
            }
            return;
        }
        // Region gating: no income (and optionally drop the trophy) outside the region.
        if (region.enabled() && !region.isInside(player.getLocation())) {
            if (itemMode() && config.regionDropOnLeave) {
                dropTrophyFrom(player);
                messages.send(player, "region.left-dropped");
            }
            return;
        }
        double multiplier = multiplier(bearer.intervalsHeld());
        double payout = config.baseAmount * multiplier;
        economy.reward(player, payout);

        PlayerStats s = stats.get(bearer.uuid(), player.getName());
        s.addEarned(payout);
        s.recordHold(bearer.heldSeconds());
        bearer.tickInterval();

        updateBossBar(bearer, player, multiplier);
        if (config.announceIncomeActionbar) {
            notify.actionBar(player, messages.get("bearer.income-actionbar",
                    "amount", economy.format(payout),
                    "currency", economy.currencyLabel(),
                    "multiplier", formatMultiplier(multiplier),
                    "time", time(bearer.heldSeconds())));
        }
    }

    public String time(long seconds) {
        return Times.format(seconds, messages.get("units.h"), messages.get("units.m"), messages.get("units.s"));
    }

    private double multiplier(int intervalsHeld) {
        if (!config.streakEnabled) {
            return 1D;
        }
        return Math.min(config.streakMaxMultiplier, 1D + intervalsHeld * config.streakPerInterval);
    }

    private static String formatMultiplier(double multiplier) {
        return String.format(Locale.US, "%.1f", multiplier);
    }

    // ---- kills -------------------------------------------------------------

    /** Handle a bearer being killed by {@code killer}. No-op if victim isn't a bearer. */
    public void handleKill(UUID victimId, Player killer) {
        if (itemMode()) {
            return; // item mode: the dropped trophy item is looted instead
        }
        TrophyBearer bearer = bearers.get(victimId);
        if (bearer == null || killer == null) {
            return;
        }
        String victimName = bearer.name();
        Player victim = Bukkit.getPlayer(victimId);
        PlayerStats killerStats = stats.get(killer.getUniqueId(), killer.getName());

        if (config.killMode == TrophyConfig.KillMode.STEAL) {
            economy.reward(killer, config.rewardOnSteal);
            killerStats.addSteal();
            killerStats.addEarned(config.rewardOnSteal);
            removeBearer(victimId, false);
            if (victim != null) {
                messages.send(victim, "bearer.lost", "killer", killer.getName());
            }
            if (config.announceSteal) {
                broadcast(messages.line("kill.steal-broadcast", "killer", killer.getName(), "victim", victimName));
            }
            messages.send(killer, "kill.steal-reward",
                    "amount", economy.format(config.rewardOnSteal), "currency", economy.currencyLabel());
            if (config.soundEnabled) {
                notify.sound(killer, config.soundSteal, 1f, 1f);
            }
            if (!assignBearer(killer)) {
                scheduleFill(); // killer can't carry (world/game-mode) -> re-roll instead
            }
        } else {
            economy.reward(killer, config.bountyAmount);
            killerStats.addSteal();
            killerStats.addEarned(config.bountyAmount);
            removeBearer(victimId, true);
            if (victim != null) {
                messages.send(victim, "bearer.lost", "killer", killer.getName());
            }
            if (config.announceSteal) {
                broadcast(messages.line("kill.bounty-broadcast", "killer", killer.getName(), "victim", victimName));
            }
            messages.send(killer, "kill.bounty-reward",
                    "amount", economy.format(config.bountyAmount), "currency", economy.currencyLabel());
            if (config.soundEnabled) {
                notify.sound(killer, config.soundSteal, 1f, 1f);
            }
        }
    }

    // ---- logout ------------------------------------------------------------

    public void handleBearerQuit(UUID uuid, String name) {
        if (!isBearer(uuid) || config.logoutPolicy != TrophyConfig.LogoutPolicy.DROP) {
            return;
        }
        if (config.logoutGraceSeconds <= 0) {
            removeBearer(uuid, true);
            broadcast(messages.line("bearer.logout-dropped", "player", name));
            return;
        }
        scheduler.runGlobalLater(() -> {
            if (Bukkit.getPlayer(uuid) == null && isBearer(uuid)) {
                removeBearer(uuid, true);
                broadcast(messages.line("bearer.logout-dropped", "player", name));
            }
        }, config.logoutGraceSeconds * 20L);
    }

    // ---- rounds ------------------------------------------------------------

    private void endRound() {
        PlayerStats winner = stats.endRoundAndGetWinner();
        if (winner != null) {
            broadcast(messages.line("round.winner",
                    "player", winner.name(), "amount", economy.format(winner.roundEarned()),
                    "currency", economy.currencyLabel()));
        } else {
            broadcast(messages.line("round.no-winner"));
        }
        stop();
        if (config.autoStart) {
            scheduler.runGlobalLater(this::tryAutoStart, Math.max(1L, config.restartDelaySeconds * 20L));
        }
    }

    /** Re-apply glow/boss-bar when a bearer rejoins (used by the 'keep' policy). */
    public void reapplyVisualsIfBearer(Player player) {
        TrophyBearer bearer = bearers.get(player.getUniqueId());
        if (bearer == null) {
            return;
        }
        if (config.glow) {
            setGlow(player, true);
        }
        if (config.bossbarEnabled) {
            BossBar bar = bearer.bossBar();
            if (bar == null) {
                createBossBar(bearer, player);
            } else {
                scheduler.runAtEntity(player, () -> bar.addPlayer(player));
            }
        }
    }

    // ---- tracking ----------------------------------------------------------

    /** Nearest online bearer in the viewer's world, or null. */
    public Player nearestBearer(Player viewer) {
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (TrophyBearer bearer : bearers.values()) {
            if (bearer.uuid().equals(viewer.getUniqueId())) {
                continue;
            }
            Player p = Bukkit.getPlayer(bearer.uuid());
            if (p == null || !p.getWorld().equals(viewer.getWorld())) {
                continue;
            }
            double d = p.getLocation().distanceSquared(viewer.getLocation());
            if (d < best) {
                best = d;
                nearest = p;
            }
        }
        return nearest;
    }

    // ---- helpers -----------------------------------------------------------

    private void setGlow(Player player, boolean glowing) {
        scheduler.runAtEntity(player, () -> glow(player, glowing));
    }

    /** The mark survives a crash: the server saves the glow with the player, so on joining we know it is ours. */
    private void glow(Player player, boolean glowing) {
        player.setGlowing(glowing);
        if (glowing) {
            player.getPersistentDataContainer().set(glowKey, PersistentDataType.BYTE, (byte) 1);
        } else {
            player.getPersistentDataContainer().remove(glowKey);
        }
    }

    /** Clears what a finished hunt or a crash left on the player. Runs on the player's own thread. */
    public void cleanUp(Player player) {
        sweep(player);
        if (!isBearer(player.getUniqueId()) && player.getPersistentDataContainer().has(glowKey, PersistentDataType.BYTE)) {
            glow(player, false);
        }
    }

    // ---- trophy item helpers (item mode) -----------------------------------

    private void giveTrophyItem(Player player) {
        String id = UUID.randomUUID().toString();
        live.add(id);
        seen(id);
        ItemStack item = trophyItems.create(id);
        scheduler.runAtEntity(player, () -> {
            for (ItemStack rest : player.getInventory().addItem(item).values()) {
                decorateDroppedTrophy(player.getWorld().dropItem(player.getLocation(), rest));
                onTrophyReleased(player.getUniqueId()); // no room: it lies at the feet
            }
        });
    }

    /** A trophy of the hunt that is running now. */
    public boolean isLive(ItemStack stack) {
        return trophyItems.isTrophy(stack) && live.contains(trophyItems.id(stack));
    }

    public boolean playerHoldsTrophy(Player player) {
        if (player == null) {
            return false;
        }
        for (ItemStack it : player.getInventory().getContents()) {
            if (isLive(it)) {
                return true;
            }
        }
        return isLive(player.getItemOnCursor());
    }

    /** Takes every trophy that is not part of a running hunt out of the inventory. Runs on the player's own thread. */
    private void sweep(Player player) {
        take(player, stack -> !isLive(stack));
        held(player).forEach(this::seen);
    }

    private List<String> held(Player player) {
        List<String> ids = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (isLive(stack)) {
                ids.add(trophyItems.id(stack));
            }
        }
        if (isLive(player.getItemOnCursor())) {
            ids.add(trophyItems.id(player.getItemOnCursor()));
        }
        return ids;
    }

    private void seen(String id) {
        if (live.contains(id)) {
            carried.put(id, new Carried(payout));
        }
    }

    /** The player leaves and may keep his trophy: it is not hidden, however long he stays away. Runs on his own thread. */
    public void leaves(Player player) {
        if (config.logoutPolicy == TrophyConfig.LogoutPolicy.KEEP) {
            held(player).forEach(id -> carried.put(id, new Carried(Integer.MAX_VALUE)));
        }
    }

    /** A trophy that nobody carried at two payouts and that does not lie around is hidden: it counts as lost. */
    private void findHidden() {
        if (!running) {
            return;
        }
        long before = System.currentTimeMillis() - config.respawnDelaySeconds * 1000L;
        boolean lost = false;
        for (Map.Entry<String, Carried> e : carried.entrySet()) {
            Carried c = e.getValue();
            if (c.payout < payout - 1 && c.at <= before && carried.remove(e.getKey(), c)) {
                wonBy.remove(e.getKey());
                lost |= live.remove(e.getKey());
            }
        }
        if (lost) {
            refill = true;
            fillBearers(); // the delay is over already
        }
    }

    /** Takes matching trophies out of the inventory and the cursor. @return what was taken */
    private List<ItemStack> take(Player player, java.util.function.Predicate<ItemStack> which) {
        List<ItemStack> out = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (trophyItems.isTrophy(contents[i]) && which.test(contents[i])) {
                out.add(contents[i].clone());
                player.getInventory().setItem(i, null);
            }
        }
        ItemStack cursor = player.getItemOnCursor();
        if (trophyItems.isTrophy(cursor) && which.test(cursor)) {
            out.add(cursor.clone());
            player.setItemOnCursor(null);
        }
        return out;
    }

    private void sweepAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            scheduler.runAtEntity(p, () -> sweep(p));
        }
    }

    /** The hunt is over: trophies disappear from inventories and from the ground. */
    private void killTrophies() {
        live.clear();
        carried.clear();
        wonBy.clear();
        refill = false;
        for (Lying l : ground.values()) {
            Item item = l.item;
            scheduler.runAtEntity(item, item::remove, () -> { });
        }
        ground.clear();
        if (groundTask != null) {
            groundTask.cancel();
            groundTask = null;
        }
        sweepAll();
    }

    /** /trophy remove: takes the trophy away and gives it to somebody else a little later. */
    public void confiscate(Player player) {
        boolean items = itemMode();
        removeBearer(player.getUniqueId(), true);
        if (items) {
            scheduler.runAtEntity(player, () -> {
                for (ItemStack taken : take(player, stack -> true)) {
                    loseTrophy(trophyItems.id(taken));
                }
            });
        }
    }

    /** This trophy is gone for good (void, /kill, another plugin); a new one comes after the usual delay. */
    public void loseTrophy(String id) {
        wonBy.remove(id);
        carried.remove(id);
        if (live.remove(id) && running) {
            refill = true;
            scheduleFill();
        }
    }

    /** Once a second: notices lying trophies that fell into the void or were removed by something. */
    private void watchGround() {
        for (Map.Entry<UUID, Lying> e : ground.entrySet()) {
            Lying l = e.getValue();
            scheduler.runAtEntity(l.item, () -> {
                l.at = l.item.getLocation();
                l.missing = 0;
                if (l.at.getY() < minHeight(l.at.getWorld()) - 2 && ground.remove(e.getKey(), l)) {
                    l.item.remove();
                    loseTrophy(l.id);
                }
            }, () -> scheduler.runAtLocation(l.at, () -> searchGround(e.getKey(), l)));
        }
    }

    /** The entity object is dead: its chunk was unloaded (and maybe loaded again), or the item is really gone. */
    private void searchGround(UUID entity, Lying l) {
        if (ground.get(entity) != l || !l.at.getWorld().isChunkLoaded(l.at.getBlockX() >> 4, l.at.getBlockZ() >> 4)) {
            return; // sleeps in an unloaded chunk
        }
        for (Entity near : l.at.getWorld().getNearbyEntities(l.at, 8, 8, 8)) {
            if (near instanceof Item && near.isValid() && l.id.equals(trophyItems.id(((Item) near).getItemStack()))) {
                l.item = (Item) near;
                l.missing = 0;
                return;
            }
        }
        // Entities of a chunk arrive a moment after its blocks, so do not believe it at once.
        if (++l.missing >= 5 && ground.remove(entity, l)) {
            loseTrophy(l.id);
        }
    }

    private static int minHeight(World world) {
        try {
            return (Integer) World.class.getMethod("getMinHeight").invoke(world);
        } catch (ReflectiveOperationException e) {
            return 0; // before 1.17
        }
    }

    /** Eject the player's trophies onto the ground and release their bearer status. */
    public void dropTrophyFrom(Player player) {
        if (player != null) {
            scheduler.runAtEntity(player, () -> dropTrophyNow(player));
        }
    }

    /** Drop the player's trophies right here on the current thread (for quit events). */
    public void dropTrophyNow(Player player) {
        if (player == null) {
            return;
        }
        for (ItemStack one : take(player, this::isLive)) {
            dropTrophy(player.getLocation(), one);
        }
        onTrophyReleased(player.getUniqueId());
    }

    /** Drops a trophy; in the void it would be lost for everybody, so there it is given to somebody else instead. */
    public void dropTrophy(Location where, ItemStack trophy) {
        if (where.getY() < minHeight(where.getWorld())) {
            loseTrophy(trophyItems.id(trophy));
        } else {
            decorateDroppedTrophy(where.getWorld().dropItem(where, trophy));
        }
    }

    /** The trophy is not on the ground any more. */
    public void pickedFromGround(Item entity) {
        ground.remove(entity.getUniqueId());
    }

    /** Make a dropped trophy item glow, show its name, and resist destruction. */
    public void decorateDroppedTrophy(Item entity) {
        if (entity == null) {
            return;
        }
        if (isLive(entity.getItemStack())) {
            String id = trophyItems.id(entity.getItemStack());
            ground.put(entity.getUniqueId(), new Lying(id, entity));
            carried.remove(id);
        }
        try {
            if (config.dropGlow) {
                entity.setGlowing(true);
            }
            ItemStack stack = entity.getItemStack();
            if (stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()) {
                entity.setCustomName(stack.getItemMeta().getDisplayName());
                entity.setCustomNameVisible(true);
            }
            entity.setInvulnerable(true);
        } catch (Throwable ignored) {
            // older API without some setters; glow/name are best-effort
        }
    }

    public TrophyItemFactory trophyItems() {
        return trophyItems;
    }

    private void createBossBar(TrophyBearer bearer, Player player) {
        BarColor color = enumOr(BarColor.class, config.bossbarColor, BarColor.YELLOW);
        BarStyle style = enumOr(BarStyle.class, config.bossbarStyle, BarStyle.SOLID);
        BossBar bar = Bukkit.createBossBar(messages.get("bearer.bossbar",
                "time", time(0), "multiplier", "1.0"), color, style);
        bar.setProgress(config.streakEnabled ? 0D : 1D);
        bearer.bossBar(bar);
        scheduler.runAtEntity(player, () -> {
            bar.addPlayer(player);
            bar.setVisible(true);
        });
    }

    private void updateBossBar(TrophyBearer bearer, Player player, double multiplier) {
        BossBar bar = bearer.bossBar();
        if (bar == null) {
            return;
        }
        double progress = 1D;
        if (config.streakEnabled && config.streakMaxMultiplier > 1D) {
            progress = (multiplier - 1D) / (config.streakMaxMultiplier - 1D);
            if (progress < 0D) progress = 0D;
            if (progress > 1D) progress = 1D;
        }
        final double finalProgress = progress;
        final String title = messages.get("bearer.bossbar",
                "time", time(bearer.heldSeconds()),
                "multiplier", formatMultiplier(multiplier));
        scheduler.runAtEntity(player, () -> {
            bar.setTitle(title);
            bar.setProgress(finalProgress);
        });
    }

    public void broadcast(String message) {
        if (message == null || message.isEmpty()) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, String value, E fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT).trim());
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    // ---- reload ------------------------------------------------------------

    public void applyReload(TrophyConfig newConfig, Messages newMessages) {
        boolean intervalChanged = this.config.incomeIntervalSeconds != newConfig.incomeIntervalSeconds;
        boolean modeChanged = this.config.trophyMode != newConfig.trophyMode;
        if (running && modeChanged) {
            stop(); // items and virtual trophies do not mix; /trophy start or auto-start begins anew
        }
        this.config = newConfig;
        this.messages = newMessages;
        this.eligibility.updateConfig(newConfig);
        this.region.updateConfig(newConfig);
        this.trophyItems.updateConfig(newConfig);
        if (running && intervalChanged && incomeTask != null) {
            incomeTask.cancel();
            startIncomeTask();
        }
        if (modeChanged) {
            tryAutoStart();
        }
    }

    public void shutdownClearVisuals() {
        for (UUID id : new ArrayList<>(bearers.keySet())) {
            TrophyBearer bearer = bearers.get(id);
            if (bearer != null && bearer.bossBar() != null) {
                bearer.bossBar().removeAll();
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null && config.glow) {
                try {
                    glow(p, false);
                } catch (RuntimeException e) {
                    // Folia: the player belongs to another thread here; the glow is cleared when they join again
                }
            }
        }
        bearers.clear();
        running = false;
    }
}
