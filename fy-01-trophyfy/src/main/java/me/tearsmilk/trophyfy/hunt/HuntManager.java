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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Orchestrates the whole trophy hunt: bearers, income, kills, rounds. */
public final class HuntManager {

    private final Plugin plugin;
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
    private volatile long roundEndMillis;
    private volatile long nextFillAllowedMillis;

    public HuntManager(Plugin plugin, SchedulerAdapter scheduler, Notify notify,
                       EconomyService economy, StatsManager stats, EligibilityService eligibility,
                       TrophyItemFactory trophyItems, RegionService region,
                       TrophyConfig config, Messages messages) {
        this.plugin = plugin;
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
        // In item mode the trophy item itself stays in play, so never re-roll.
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
        while (bearers.size() < target && guard++ < target + 1) {
            List<Player> picked = eligibility.pickRandom(1);
            if (picked.isEmpty()) {
                break;
            }
            assignBearer(picked.get(0));
        }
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
        for (TrophyBearer bearer : bearers.values()) {
            Player player = Bukkit.getPlayer(bearer.uuid());
            if (player == null || !player.isOnline()) {
                continue; // offline bearer (keep policy) earns nothing until back
            }
            if (!eligibility.isWorldAllowed(player.getWorld().getName())
                    || !config.allowGamemodes.contains(player.getGameMode())) {
                removeBearer(bearer.uuid(), true); // drifted into a safe/disallowed state
                continue;
            }
            // Item-mode sanity: if they somehow no longer hold a trophy, release them.
            if (itemMode() && !playerHoldsTrophy(player)) {
                onTrophyReleased(bearer.uuid());
                continue;
            }
            // Region gating: no income (and optionally drop the trophy) outside the region.
            if (region.enabled() && !region.isInside(player.getLocation())) {
                if (itemMode() && config.regionDropOnLeave) {
                    dropTrophyFrom(player);
                    messages.send(player, "region.left-dropped");
                }
                continue;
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
                        "time", Times.format(bearer.heldSeconds())));
            }
        }
        if (!itemMode()) {
            fillBearers(); // item mode keeps a fixed set of physical trophies
        }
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
        scheduler.runAtEntity(player, () -> player.setGlowing(glowing));
    }

    // ---- trophy item helpers (item mode) -----------------------------------

    private void giveTrophyItem(Player player) {
        ItemStack item = trophyItems.create();
        scheduler.runAtEntity(player, () -> {
            java.util.Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
            for (ItemStack rest : leftover.values()) {
                decorateDroppedTrophy(player.getWorld().dropItem(player.getLocation(), rest));
            }
        });
    }

    public boolean playerHoldsTrophy(Player player) {
        if (player == null) {
            return false;
        }
        for (ItemStack it : player.getInventory().getContents()) {
            if (trophyItems.isTrophy(it)) {
                return true;
            }
        }
        return false;
    }

    private ItemStack removeOneTrophyFrom(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (trophyItems.isTrophy(it)) {
                ItemStack one = it.clone();
                one.setAmount(1);
                if (it.getAmount() > 1) {
                    it.setAmount(it.getAmount() - 1);
                    player.getInventory().setItem(i, it);
                } else {
                    player.getInventory().setItem(i, null);
                }
                return one;
            }
        }
        return null;
    }

    /** Eject the player's trophy onto the ground and release their bearer status. */
    public void dropTrophyFrom(Player player) {
        if (player == null) {
            return;
        }
        final Location where = player.getLocation();
        scheduler.runAtEntity(player, () -> {
            ItemStack one = removeOneTrophyFrom(player);
            if (one != null) {
                decorateDroppedTrophy(player.getWorld().dropItem(where, one));
            }
        });
        onTrophyReleased(player.getUniqueId());
    }

    /** Drop the player's trophy right here on the current thread (for quit events). */
    public void dropTrophyNow(Player player) {
        if (player == null) {
            return;
        }
        ItemStack one = removeOneTrophyFrom(player);
        if (one != null) {
            decorateDroppedTrophy(player.getWorld().dropItem(player.getLocation(), one));
        }
        onTrophyReleased(player.getUniqueId());
    }

    /** Make a dropped trophy item glow, show its name, and resist destruction. */
    public void decorateDroppedTrophy(Item entity) {
        if (entity == null) {
            return;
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
                "time", "0s", "multiplier", "1.0"), color, style);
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
                "time", Times.format(bearer.heldSeconds()),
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
        this.config = newConfig;
        this.messages = newMessages;
        this.eligibility.updateConfig(newConfig);
        this.region.updateConfig(newConfig);
        this.trophyItems.updateConfig(newConfig);
        if (running && intervalChanged && incomeTask != null) {
            incomeTask.cancel();
            startIncomeTask();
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
                p.setGlowing(false);
            }
        }
        bearers.clear();
    }
}
