package me.tearsmilk.buyerfy.core;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Everything the whole server shares: prices, demand, limits, the week, boosters, earnings. One lock for all of it, held
 * only for arithmetic and one line of the log: on Folia players sell on several threads. What is in memory is always the
 * last snapshot plus the lines of the log behind it.
 */
public final class Market {

    /** Where lines go. */
    public interface Log {
        void line(String line) throws IOException;
    }

    /** Something everybody may be told. */
    public enum Change { ROTATION, HOT, SEASON }

    private static final class Account {
        String name = "";
        final Map<String, Double> earned = new LinkedHashMap<>();
        long sold;
        long seasonSold;
        long lastTime;
    }

    public static final class Booster {
        public final double multiplier;
        public final long until;

        Booster(double multiplier, long until) {
            this.multiplier = multiplier;
            this.until = until;
        }
    }

    /** What a menu shows of one thing. */
    public static final class Offer {
        public Goods goods;
        public boolean season;
        /** Of the next piece, without the multiplier of a player. */
        public double price;
        /** Of this rotation, without demand and the hot bonus. */
        public double base;
        /** Of the last rotation, 0 = it was not bought then. */
        public double previous;
        /** 100 = the full price, less = a lot was sold lately. */
        public double demand;
        public boolean hot;
        /** How many more the player may sell, -1 = no limit. */
        public int left;
        /** 0 = none. */
        public int limit;
        /** Seasonal: what it brings outside of the season. */
        public double usual;
    }

    /** A booster for everybody. */
    public static final UUID ALL = new UUID(0L, 0L);

    private final Log log;
    private final Random random;
    private Rules rules = new Rules();
    private Map<String, Goods> goods = new LinkedHashMap<>();
    /** Null = season.yml cannot be read, the goods of this week go on as they are. */
    private Map<String, Goods> pool = new LinkedHashMap<>();

    private long rotation;
    private long next;
    private final Map<String, Double> prices = new LinkedHashMap<>();
    private final Map<String, Double> previous = new LinkedHashMap<>();
    private String hot = "";
    private long hotNext;
    /** Percent points down, and when that was true. */
    private final Map<String, double[]> drops = new HashMap<>();

    /** First day of the week the seasonal goods belong to. It never goes back. */
    private String week = "";
    private int roll;
    private final Map<String, Goods> seasonal = new LinkedHashMap<>();
    private final Map<String, Double> seasonPrices = new LinkedHashMap<>();

    private String day = "";
    private final Map<UUID, Map<String, Integer>> usedRotation = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> usedDay = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> usedWeek = new HashMap<>();
    private final Map<UUID, Booster> boosters = new HashMap<>();
    private final Map<UUID, Account> accounts = new HashMap<>();
    /** The items are gone, and nobody knows whether the money arrived: the server died. */
    private final Map<String, Sale> unsure = new LinkedHashMap<>();
    /** Sales from before a crash. The inventory of the player may be older than they are, then the items are in it again. */
    private final Map<UUID, List<Sale>> doubtful = new LinkedHashMap<>();
    /** Who has sold something since he joined. */
    private final Set<UUID> sold = new HashSet<>();

    private final Set<Change> changes = new LinkedHashSet<>();
    /** Sales between {@link #reserve} and their end. */
    private int open;
    private boolean dirty;
    /** While the log is read nothing is written into it. */
    private boolean replaying;

    public Market(Log log, Random random) {
        this.log = log;
        this.random = random;
    }

    // ---------------------------------------------------------------- the config

    /** Before the log is read: it only says what was sold, not what that did to the prices. */
    public synchronized void prepare(Rules rules, Collection<Goods> list) {
        this.rules = rules;
        goods = map(list);
    }

    private static Map<String, Goods> map(Collection<Goods> list) {
        Map<String, Goods> out = new LinkedHashMap<>();
        list.forEach(g -> out.put(g.key, g));
        return out;
    }

    /** @param seasonPool null when season.yml has a mistake: this week stays as it is */
    public synchronized void configure(Rules rules, Collection<Goods> list, Collection<Goods> seasonPool, long now) {
        this.rules = rules;
        Set<String> known = goods.keySet();
        goods = map(list);
        prices.keySet().retainAll(goods.keySet());
        previous.keySet().retainAll(goods.keySet());
        if (rotation > 0) {
            for (Goods g : list) {
                Double price = prices.get(g.key);
                boolean added = price == null && (rules.rotationItems <= 0 || g.always || !known.contains(g.key));
                if (added || price != null && (price < Pricing.cents(g.min) || price > Pricing.cents(g.max))) {
                    prices.put(g.key, draw(g));
                }
            }
        }
        pool = seasonPool == null ? null : map(seasonPool);
        if (pool != null && !pool.isEmpty()) {
            seasonal.keySet().retainAll(pool.keySet()); // taken out of the file: not bought any more
            seasonPrices.keySet().retainAll(pool.keySet());
            seasonal.replaceAll((k, g) -> pool.get(k));
        }
        advance(now);
        if (rotation == 0 || prices.isEmpty() && !goods.isEmpty()) {
            rotate(now);
            advance(now);
        }
        dirty = true;
        write("T");
    }

    private double draw(Goods g) {
        return Pricing.cents(g.min + (g.max - g.min) * random.nextDouble());
    }

    // ---------------------------------------------------------------- time

    /** Every second. @return what has changed since the last call, each once */
    public synchronized List<Change> tick(long now) {
        advance(now);
        List<Change> out = new ArrayList<>(changes);
        changes.clear();
        return out;
    }

    /** Called before anything is looked at, so nobody ever sells at the prices of a time that is over. */
    private void advance(long now) {
        String today = Instant.ofEpochMilli(now).atZone(rules.zone).toLocalDate().toString();
        if (today.compareTo(day) > 0 || !day.isEmpty() && LocalDate.parse(today).plusDays(7).toString().compareTo(day) < 0) {
            day = today; // far ahead: the server was started once with a wrong clock
            usedDay.clear();
            dirty = true;
        }
        long period = rules.rotationMinutes * 60000L;
        if (period <= 0) {
            next = 0;
        } else if (rotation > 0) {
            if (next == 0 || next - now > period) { // switched on just now, or the clock was set back
                next = now + period;
                dirty = true;
            } else if (now >= next) {
                rotate(next + period > now ? next + period : now + period, now);
            }
        }
        if (!rules.hot || rules.hotMinutes <= 0) {
            hot = "";
            hotNext = 0;
        } else if (rotation > 0 && (now >= hotNext || hotNext - now > rules.hotMinutes * 60000L || !hot.isEmpty() && !prices.containsKey(hot))) {
            hot(null, now);
        }
        if (rules.season) {
            LocalDate begun = rules.week.week(now);
            // a week that is over never comes back, but one far ahead comes from a clock that was wrong once
            if (begun.toString().compareTo(week) > 0 || begun.plusWeeks(1).toString().compareTo(week) < 0) {
                week = begun.toString();
                roll = 0;
                season(new SeasonPick(pool(), rules).week(WeekClock.number(begun)));
            } else if (seasonPrices.isEmpty() && !pool().isEmpty()) { // the file was empty or broken until now
                fill(new SeasonPick(pool(), rules).week(WeekClock.number(LocalDate.parse(week))));
            }
        }
        if (boosters.values().removeIf(b -> b.until <= now)) {
            dirty = true;
        }
    }

    private Collection<Goods> pool() {
        return pool == null ? Collections.emptyList() : pool.values();
    }

    /** New prices for everybody. */
    public synchronized void rotate(long now) {
        rotate(rules.rotationMinutes > 0 ? now + rules.rotationMinutes * 60000L : 0, now);
    }

    private void rotate(long until, long now) {
        previous.clear();
        previous.putAll(prices);
        prices.clear();
        Set<String> chosen = choose();
        for (Goods g : goods.values()) {
            if (chosen.contains(g.key)) {
                prices.put(g.key, draw(g));
            }
        }
        rotation++;
        next = until;
        usedRotation.clear();
        changes.add(Change.ROTATION);
        dirty = true;
        write("T");
    }

    private Set<String> choose() {
        if (rules.rotationItems <= 0 || rules.rotationItems >= goods.size()) {
            return goods.keySet();
        }
        Set<String> out = new LinkedHashSet<>();
        Map<Goods, Double> order = new LinkedHashMap<>();
        for (Goods g : goods.values()) {
            if (g.always) {
                out.add(g.key);
            } else if (g.weight > 0) {
                order.put(g, Math.pow(random.nextDouble(), 1D / g.weight));
            }
        }
        List<Goods> drawn = new ArrayList<>(order.keySet());
        drawn.sort(Comparator.comparing(g -> -order.get(g)));
        for (Goods g : drawn) {
            if (out.size() < rules.rotationItems) {
                out.add(g.key);
            }
        }
        return out;
    }

    /** @param key null = by chance. @return false when it is not bought now */
    public synchronized boolean hot(String key, long now) {
        if (key != null && !prices.containsKey(key)) {
            return false;
        }
        List<String> all = new ArrayList<>(prices.keySet());
        if (all.size() > 1) {
            all.remove(hot);
        }
        hot = key != null ? key : all.isEmpty() ? "" : all.get(random.nextInt(all.size()));
        hotNext = now + Math.max(1, rules.hotMinutes) * 60000L;
        if (!hot.isEmpty()) {
            changes.add(Change.HOT);
        }
        dirty = true;
        write("H");
        return true;
    }

    private void season(List<Goods> list) {
        usedWeek.clear();
        seasonal.clear();
        seasonPrices.clear();
        fill(list);
        if (!seasonal.isEmpty()) {
            changes.add(Change.SEASON);
        }
    }

    private void fill(List<Goods> list) {
        for (Goods g : list) {
            seasonal.put(g.key, g);
            seasonPrices.put(g.key, Pricing.cents(g.min * (g.factor > 0 ? g.factor : rules.seasonFactor)));
        }
        dirty = true;
        write("W");
    }

    /** By command: other goods for the rest of this week, limits start again. @return false when there is nothing to choose from */
    public synchronized boolean rotateSeason(long now) {
        advance(now);
        if (!rules.season || pool().isEmpty()) {
            return false;
        }
        roll++;
        season(new SeasonPick(pool(), rules).again(WeekClock.number(LocalDate.parse(week)), roll, new HashSet<>(seasonal.keySet())));
        return true;
    }

    /** The price for the rest of this week. */
    public synchronized boolean seasonPrice(String key, double price) {
        if (!seasonPrices.containsKey(key)) {
            return false;
        }
        seasonPrices.put(key, Pricing.cents(price));
        dirty = true;
        write("W");
        return true;
    }

    // ---------------------------------------------------------------- looking

    /** Milliseconds, 0 = never. */
    public synchronized long rotationTime(long now) {
        return next == 0 ? 0 : Math.max(0, next - now);
    }

    public synchronized long hotTime(long now) {
        return hot.isEmpty() ? 0 : Math.max(0, hotNext - now);
    }

    public synchronized long seasonTime(long now) {
        if (!rules.season) {
            return 0;
        }
        long at = rules.week.next(now);
        for (int i = 0; i < 520 && rules.week.week(at).toString().compareTo(week) <= 0; i++) { // the clock was set back
            at = rules.week.next(at);
        }
        return at - now;
    }

    public synchronized String hot() {
        return hot;
    }

    /** Names the seasonal goods of this moment: another one means other goods. */
    public synchronized String week() {
        return week + (roll > 0 ? "#" + roll : "");
    }

    public synchronized Goods goods(String key, boolean season) {
        return (season ? seasonal : goods).get(key);
    }

    /** What is bought now, in the order of the file. */
    public synchronized List<Offer> offers(boolean season, UUID player, boolean noLimit, long now) {
        advance(now);
        List<Offer> out = new ArrayList<>();
        for (Goods g : season ? seasonal.values() : goods.values()) {
            Offer o = look(g, season, player, noLimit, now);
            if (o != null) {
                out.add(o);
            }
        }
        return out;
    }

    /** Null when it is not bought now. */
    public synchronized Offer offer(String key, boolean season, UUID player, boolean noLimit, long now) {
        advance(now);
        Goods g = goods(key, season);
        return g == null ? null : look(g, season, player, noLimit, now);
    }

    private boolean bought(Goods g, boolean season) {
        return g != null && (season ? rules.season && seasonPrices.containsKey(g.key) : prices.containsKey(g.key));
    }

    private Offer look(Goods g, boolean season, UUID player, boolean noLimit, long now) {
        if (!bought(g, season)) {
            return null;
        }
        Offer o = new Offer();
        o.goods = g;
        o.season = season;
        o.base = (season ? seasonPrices : prices).get(g.key);
        o.price = unit(g, season, now);
        o.previous = season ? 0 : previous.getOrDefault(g.key, 0D);
        o.demand = season ? 100 : 100 - Math.min(rules.most(), drop(g.key, now));
        o.hot = !season && g.key.equals(hot);
        o.limit = Math.max(0, limit(g, season));
        o.left = player == null || noLimit ? -1 : left(player, g, season);
        if (season) {
            Goods same = goods.values().stream().filter(n -> n.item.equalsIgnoreCase(g.item) && prices.containsKey(n.key)).findFirst().orElse(null);
            o.usual = same == null ? g.min : unit(same, false, now);
        }
        return o;
    }

    private double drop(String key, long now) {
        double[] d = drops.get(key);
        return d == null || !rules.demand ? 0 : Pricing.recovered(d[0], rules.demandRecovery, now - (long) d[1]);
    }

    /** Of the next piece, without the multiplier of a player. */
    private double unit(Goods g, boolean season, long now) {
        return season ? seasonPrices.get(g.key) : prices.get(g.key) * hotFactor(g) * (100 - Math.min(rules.most(), drop(g.key, now))) / 100D;
    }

    private double hotFactor(Goods g) {
        return g.key.equals(hot) ? 1 + Math.max(0, rules.hotBonus) / 100D : 1;
    }

    private int limit(Goods g, boolean season) {
        return g.limit >= 0 ? g.limit : season ? rules.seasonLimit : rules.limitRotation;
    }

    /** -1 = no limit. */
    private int left(UUID player, Goods g, boolean season) {
        int per = limit(g, season);
        int out = per <= 0 ? Integer.MAX_VALUE : per - used(season ? usedWeek : usedRotation, player, g.key);
        int perDay = season ? 0 : g.dayLimit >= 0 ? g.dayLimit : rules.limitDay;
        if (perDay > 0) {
            out = Math.min(out, perDay - used(usedDay, player, g.key));
        }
        return out == Integer.MAX_VALUE ? -1 : Math.max(0, out);
    }

    private static int used(Map<UUID, Map<String, Integer>> in, UUID player, String key) {
        Map<String, Integer> mine = in.get(player);
        return mine == null ? 0 : mine.getOrDefault(key, 0);
    }

    private static void use(Map<UUID, Map<String, Integer>> in, UUID player, String key, int amount) {
        Map<String, Integer> mine = in.computeIfAbsent(player, k -> new HashMap<>());
        if (mine.merge(key, amount, Integer::sum) <= 0) {
            mine.remove(key);
        }
        if (mine.isEmpty()) {
            in.remove(player);
        }
    }

    /** What so many pieces bring now, for a menu. Nothing is reserved. */
    public synchronized double quote(String key, boolean season, UUID player, double rank, int amount, long now) {
        Goods g = goods(key, season);
        if (!bought(g, season)) {
            return 0;
        }
        return season ? seasonPrices.get(key) * amount
                : Pricing.sum(prices.get(key) * hotFactor(g), amount, drop(key, now), rules.step(g), rules.most()) * multiplier(player, rank, now, g.category);
    }

    public synchronized Map<String, Double> prices(boolean season) {
        return new LinkedHashMap<>(season ? seasonPrices : prices);
    }

    // ---------------------------------------------------------------- boosters

    /** @param minutes 0 = take it away */
    public synchronized void boost(UUID player, double multiplier, double minutes, long now) {
        if (minutes <= 0) {
            boosters.remove(player);
        } else {
            boosters.put(player, new Booster(multiplier, now + (long) (minutes * 60000L)));
        }
        dirty = true;
        write("K", player, multiplier, minutes <= 0 ? 0 : boosters.get(player).until);
    }

    public synchronized Booster booster(UUID player, long now) {
        Booster b = boosters.get(player);
        return b == null || b.until <= now ? null : b;
    }

    /** Sale multipliers a player has won (trade stages), on top of rank and boosters. */
    public interface Own {
        /**
         * @param base   rank and boosters
         * @param amount how many items are sold: a multiplier counts only for the items it has left
         * @return the average multiplier of these items
         */
        double multiplier(UUID player, String category, int amount, double base);
    }

    private volatile Own buffs = (player, category, amount, base) -> base;

    public void buffs(Own b) {
        buffs = b == null ? (player, category, amount, base) -> base : b;
    }

    /** Whether boosters (and the multipliers of players) multiply, else the highest counts. */
    public synchronized boolean multiplies() {
        return rules.boostersMultiply;
    }

    /** What the price of normal goods is multiplied with: rank, boosters and his multipliers for everything. */
    public synchronized double multiplier(UUID player, double rank, long now) {
        return multiplier(player, rank, now, null);
    }

    /** The same for one piece of goods of one category: a multiplier of his for that category counts too. */
    public synchronized double multiplier(UUID player, double rank, long now, String category) {
        return multiplier(player, rank, now, category, 1);
    }

    /** The average multiplier of so many pieces: his own multipliers only for the pieces they have left. */
    public synchronized double multiplier(UUID player, double rank, long now, String category, int amount) {
        double base = boosted(player, rank, now);
        return player == null ? base : buffs.multiplier(player, category, Math.max(1, amount), base);
    }

    /** Rank and boosters, without the multipliers of the player. */
    public synchronized double boosted(UUID player, double rank, long now) {
        double out = rank;
        for (UUID id : new UUID[] {player, ALL}) {
            Booster b = booster(id, now);
            if (b != null) {
                out = rules.boostersMultiply ? out * b.multiplier : Math.max(out, b.multiplier);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- selling

    /**
     * The price of a sale, and everything it uses up, in one step. The caller takes the items next.
     *
     * @param economy only goods paid in this currency (as it stands in the config, "" = the usual one)
     * @param whole   the currency has no cents
     */
    public synchronized Deal reserve(UUID player, double rank, boolean noLimit, boolean noSeasonLimit, String economy, List<Want> wants, boolean whole, long now) {
        advance(now);
        Deal deal = new Deal(player);
        deal.multiplier = multiplier(player, rank, now);
        deal.rotation = rotation;
        deal.day = day;
        deal.week = week();
        Set<Deal.No> why = new HashSet<>();
        double sum = 0;
        for (int i = 0; i < wants.size(); i++) {
            Want w = wants.get(i);
            List<Want.Ref> as = new ArrayList<>();
            for (Want.Ref r : w.as) {
                Goods g = goods(r.key, r.season);
                if (r.week != null && !r.week.equals(deal.week)) {
                    why.add(Deal.No.CHANGED);
                } else if (!bought(g, r.season)) {
                    why.add(Deal.No.NOT_BOUGHT);
                } else if (g.currency.equalsIgnoreCase(economy)) {
                    as.add(r);
                }
            }
            // what pays more first: an item can be seasonal and normal at the same time
            as.sort(Comparator.comparing((Want.Ref r) -> -unit(goods(r.key, r.season), r.season, now) * (r.season ? 1 : deal.multiplier)));
            int rest = Math.max(0, w.amount);
            for (Want.Ref r : as) {
                Goods g = goods(r.key, r.season);
                int left = (r.season ? noSeasonLimit : noLimit) ? -1 : left(player, g, r.season);
                int n = left < 0 ? rest : Math.min(rest, left);
                if (n > 0) {
                    Deal.Part part = take(player, g, r.season, n, i, r.season ? deal.multiplier : multiplier(player, rank, now, g.category, n), now);
                    deal.parts.add(part);
                    sum += part.sum;
                    rest -= n;
                } else if (rest > 0) {
                    why.add(Deal.No.LIMIT);
                }
            }
            deal.over += as.isEmpty() ? 0 : rest;
        }
        open++;
        deal.open = true;
        deal.total = Pricing.round(sum, whole);
        if (deal.parts.isEmpty() || deal.total <= 0) {
            deal.no = !deal.parts.isEmpty() ? Deal.No.TOO_LITTLE : why.contains(Deal.No.LIMIT) ? Deal.No.LIMIT : why.contains(Deal.No.CHANGED) ? Deal.No.CHANGED
                    : why.isEmpty() ? Deal.No.NOTHING : Deal.No.NOT_BOUGHT;
            cancel(deal);
        }
        return deal;
    }

    private Deal.Part take(UUID player, Goods g, boolean season, int n, int want, double multiplier, long now) {
        if (season) {
            use(usedWeek, player, g.key, n);
            return new Deal.Part(g, true, n, seasonPrices.get(g.key) * n, want);
        }
        double sum = Pricing.sum(prices.get(g.key) * hotFactor(g), n, drop(g.key, now), rules.step(g), rules.most()) * multiplier;
        Deal.Part part = new Deal.Part(g, false, n, sum, want);
        use(usedRotation, player, g.key, n);
        use(usedDay, player, g.key, n);
        part.drop = press(g, n, now);
        return part;
    }

    /** @return by how much the price has fallen */
    private double press(Goods g, int n, long now) {
        if (!rules.demand) {
            return 0;
        }
        double before = Math.min(rules.most(), drop(g.key, now));
        double after = Math.min(rules.most(), before + rules.step(g) * n);
        drops.put(g.key, new double[] {after, now});
        return after - before;
    }

    /** Nothing was sold: what was reserved is free again. */
    public synchronized void cancel(Deal deal) {
        if (!deal.open) {
            return;
        }
        end(deal);
        for (Deal.Part p : deal.parts) {
            giveBack(deal.player, p.goods.key, p.season, p.amount, deal.rotation, deal.day, deal.week);
            double[] d = p.season ? null : drops.get(p.goods.key);
            if (d != null) {
                d[0] = Math.max(0, d[0] - p.drop);
            }
        }
    }

    private void end(Deal deal) {
        deal.open = false;
        open--;
        dirty = true;
    }

    private void giveBack(UUID player, String key, boolean season, int amount, long ofRotation, String ofDay, String ofWeek) {
        if (season) {
            if (ofWeek.equals(week())) {
                use(usedWeek, player, key, -amount);
            }
            return;
        }
        if (ofRotation == rotation) {
            use(usedRotation, player, key, -amount);
        }
        if (ofDay.equals(day)) {
            use(usedDay, player, key, -amount);
        }
    }

    /** A line for the log. It stands there once {@link #taken} was called with it. */
    public synchronized Sale sale(Deal deal, String id, String name, String economy, long now) {
        Sale s = new Sale();
        s.id = id;
        s.time = Math.max(now, account(deal.player).lastTime + 1); // orders the sales of a player, whatever the clock does
        s.player = deal.player;
        s.name = name;
        s.economy = economy;
        s.sum = deal.total;
        s.multiplier = Math.round(deal.multiplier * 10000D) / 10000D;
        s.rotation = deal.rotation;
        s.day = deal.day;
        s.week = deal.week;
        deal.parts.forEach(p -> s.parts.add(new Sale.Part(p.goods.key, p.season, p.amount, p.sum)));
        return s;
    }

    /** The items are gone, the money comes next. @throws IOException then the items have to go back */
    public synchronized void taken(Sale s) throws IOException {
        log.line(s.line());
        remember(s);
        sold.add(s.player);
    }

    private void remember(Sale s) {
        Account a = account(s.player);
        a.name = s.name;
        a.lastTime = Math.max(a.lastTime, s.time);
        dirty = true;
    }

    /** The money has arrived. */
    public synchronized void paid(Deal deal, Sale s) {
        write("D", s.id, s.time);
        count(s);
        end(deal);
    }

    /** The economy did not take the money, the items are back. */
    public synchronized void refused(Deal deal, Sale s) {
        write("X", s.id, s.time);
        cancel(deal);
    }

    /** Nobody can tell whether the money arrived: {@link #unsure} until somebody finds out. */
    public synchronized void unclear(Deal deal, Sale s) {
        if (deal.open) {
            unsure.put(s.id, s);
            end(deal);
        }
    }

    private void count(Sale s) {
        Account a = account(s.player);
        a.earned.merge(s.economy, s.sum, Market::add);
        for (Sale.Part p : s.parts) {
            a.sold += p.amount;
            a.seasonSold += p.season ? p.amount : 0;
        }
        dirty = true;
    }

    private static double add(double a, double b) {
        return Math.round((a + b) * 100D) / 100D;
    }

    // ---------------------------------------------------------------- after a crash

    public synchronized boolean unsure(UUID player) {
        return unsure.values().stream().anyMatch(s -> s.player.equals(player));
    }

    public synchronized List<Sale> unsure() {
        return new ArrayList<>(unsure.values());
    }

    /** One line of the time before a crash, from its beginning on: which sales may be missing in the data of the players. */
    public synchronized void doubt(String[] f) {
        if (f[0].equals("S")) {
            Sale s = Sale.read(f);
            doubtful.computeIfAbsent(s.player, k -> new ArrayList<>()).add(s);
        } else if (f[0].equals("X")) {
            doubtful.values().forEach(list -> list.removeIf(s -> s.id.equals(f[1])));
        } else if (f[0].equals("L")) { // the game has saved him when he left
            doubtful.remove(UUID.fromString(f[1]));
        } else if (f[0].equals("M")) {
            List<Sale> old = doubtful.remove(UUID.fromString(f[1]));
            if (old != null) {
                doubtful.computeIfAbsent(UUID.fromString(f[2]), k -> new ArrayList<>()).addAll(old);
            }
        }
        dirty = true;
    }

    /** Sales of him that his inventory may not know, the oldest first. */
    public synchronized List<Sale> doubtful(UUID player) {
        return new ArrayList<>(doubtful.getOrDefault(player, Collections.emptyList()));
    }

    /** His data are on the disk and know all of them. */
    public synchronized void certain(UUID player) {
        dirty |= doubtful.remove(player) != null;
    }

    /** The game saves him now, with the inventory as it is. */
    public synchronized void left(UUID player) {
        if (sold.remove(player)) {
            write("L", player);
        }
    }

    /** Everybody who has sold something since he joined. */
    public synchronized Set<UUID> sold() {
        return new HashSet<>(sold);
    }

    /** Orders the sales of a player: the time of the last one. */
    public synchronized long last(UUID player) {
        Account a = accounts.get(player);
        return a == null ? 0 : a.lastTime;
    }

    /** The money is about to be paid once more, this is the balance now. */
    public synchronized void again(Sale s, double before) throws IOException {
        log.line(SaleLog.line("R", s.id, s.time, before));
        s.before = before;
        dirty = true;
    }

    public synchronized void settled(Sale s) {
        if (unsure.remove(s.id) != null) {
            write("D", s.id, s.time);
            count(s);
        }
    }

    /** What a sale uses up, when only its line is left of it. */
    private void apply(Sale s) {
        for (Sale.Part p : s.parts) {
            if (p.season) {
                if (s.week.equals(week())) {
                    use(usedWeek, s.player, p.key, p.amount);
                }
                continue;
            }
            if (s.rotation == rotation) {
                use(usedRotation, s.player, p.key, p.amount);
            }
            if (s.day.equals(day)) {
                use(usedDay, s.player, p.key, p.amount);
            }
            Goods g = goods.get(p.key);
            if (g != null) {
                press(g, p.amount, s.time);
            }
        }
    }

    /** One line behind the snapshot. Kinds that are not ours are left alone. @throws RuntimeException when it is damaged */
    public synchronized void replay(String[] f) {
        replaying = true;
        try {
            switch (f[0]) {
                case "S": {
                    Sale s = Sale.read(f);
                    if (s.day.compareTo(day) > 0) {
                        day = s.day;
                        usedDay.clear();
                    }
                    remember(s);
                    apply(s);
                    unsure.put(s.id, s);
                    break;
                }
                case "D": {
                    Sale s = unsure.remove(f[1]);
                    if (s != null) {
                        count(s);
                    }
                    break;
                }
                case "X": {
                    Sale s = unsure.remove(f[1]);
                    if (s != null) {
                        s.parts.forEach(p -> giveBack(s.player, p.key, p.season, p.amount, s.rotation, s.day, s.week));
                    }
                    break;
                }
                case "R": {
                    double before = Double.parseDouble(f[3]);
                    Sale s = unsure.get(f[1]);
                    if (s != null) {
                        s.before = before;
                    }
                    break;
                }
                case "T": {
                    long id = Long.parseLong(f[1]);
                    long until = Long.parseLong(f[2]);
                    Map<String, Double> now = numbers(f[3]);
                    if (id != rotation) {
                        usedRotation.clear();
                        previous.clear();
                        previous.putAll(prices);
                    }
                    rotation = id;
                    next = until;
                    prices.clear();
                    prices.putAll(now);
                    break;
                }
                case "H":
                    hotNext = Long.parseLong(f[2]);
                    hot = f[1];
                    break;
                case "W":
                    replayWeek(f);
                    break;
                case "K":
                    if (Long.parseLong(f[3]) == 0) {
                        boosters.remove(UUID.fromString(f[1]));
                    } else {
                        boosters.put(UUID.fromString(f[1]), new Booster(Double.parseDouble(f[2]), Long.parseLong(f[3])));
                    }
                    break;
                case "Z":
                    resetLimits(UUID.fromString(f[1]));
                    break;
                case "M":
                    move(UUID.fromString(f[1]), UUID.fromString(f[2]));
                    break;
                default:
                    return;
            }
            dirty = true;
        } finally {
            replaying = false;
        }
    }

    private void replayWeek(String[] f) {
        Map<String, Goods> list = new LinkedHashMap<>();
        for (int i = 3; i < f.length; i++) {
            Goods g = Goods.read(f[i]);
            list.put(g.key, g);
        }
        Map<String, Double> now = numbers(f[2]);
        int split = f[1].indexOf('#');
        String date = LocalDate.parse(split < 0 ? f[1] : f[1].substring(0, split)).toString();
        int again = split < 0 ? 0 : Integer.parseInt(f[1].substring(split + 1));
        if (!f[1].equals(week())) {
            usedWeek.clear();
        }
        week = date;
        roll = again;
        seasonPrices.clear();
        seasonPrices.putAll(now);
        seasonal.clear();
        seasonal.putAll(list);
    }

    private static Map<String, Double> numbers(String text) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (String one : text.split(",")) {
            int split = one.lastIndexOf('=');
            if (split > 0) {
                out.put(one.substring(0, split), Double.parseDouble(one.substring(split + 1)));
            }
        }
        return out;
    }

    private static String text(Map<String, ?> numbers) {
        List<String> out = new ArrayList<>();
        numbers.forEach((k, v) -> out.add(k + "=" + v));
        return String.join(",", out);
    }

    private void write(String kind, Object... more) {
        if (replaying) {
            return;
        }
        List<Object> f = new ArrayList<>();
        f.add(kind);
        Collections.addAll(f, more);
        if (kind.equals("T")) {
            Collections.addAll(f, rotation, next, text(prices));
        } else if (kind.equals("H")) {
            Collections.addAll(f, hot, hotNext);
        } else if (kind.equals("W")) {
            Collections.addAll(f, week(), text(seasonPrices));
            seasonal.values().forEach(g -> f.add(g.line()));
        }
        try {
            log.line(SaleLog.line(f.toArray()));
        } catch (IOException e) {
            dirty = true; // whoever writes has told the console; the next snapshot has it
        }
    }

    // ---------------------------------------------------------------- players

    private Account account(UUID player) {
        return accounts.computeIfAbsent(player, k -> new Account());
    }

    public synchronized double earned(UUID player, String economy) {
        Account a = accounts.get(player);
        return a == null ? 0 : a.earned.getOrDefault(economy, 0D);
    }

    /** Pieces sold ever. */
    public synchronized long sold(UUID player, boolean seasonal) {
        Account a = accounts.get(player);
        return a == null ? 0 : seasonal ? a.seasonSold : a.sold;
    }

    /** Names and sums, the biggest first. */
    public synchronized List<Map.Entry<String, Double>> top(String economy, int count) {
        List<Map.Entry<String, Double>> out = new ArrayList<>();
        for (Account a : accounts.values()) {
            double sum = a.earned.getOrDefault(economy, 0D);
            if (sum > 0) {
                out.add(new AbstractMap.SimpleImmutableEntry<>(a.name, sum));
            }
        }
        out.sort(Comparator.comparing((Map.Entry<String, Double> e) -> -e.getValue()).thenComparing(Map.Entry::getKey));
        return new ArrayList<>(out.subList(0, Math.min(count, out.size())));
    }

    /** Somebody who has sold something, by name in any case; null when unknown. */
    public synchronized UUID find(String name) {
        for (Map.Entry<UUID, Account> e : accounts.entrySet()) {
            if (e.getValue().name.equalsIgnoreCase(name)) {
                return e.getKey();
            }
        }
        return null;
    }

    public synchronized void resetLimits(UUID player) {
        usedRotation.remove(player);
        usedDay.remove(player);
        usedWeek.remove(player);
        dirty = true;
        write("Z", player);
    }

    /** The player has a new id. @return whether there was anything */
    public synchronized boolean move(UUID from, UUID to) {
        boolean found = false;
        for (Map<UUID, Map<String, Integer>> used : Arrays.asList(usedRotation, usedDay, usedWeek)) {
            Map<String, Integer> old = used.remove(from);
            if (old != null) {
                old.forEach((k, n) -> use(used, to, k, n));
                found = true;
            }
        }
        Booster b = boosters.remove(from);
        if (b != null) {
            boosters.merge(to, b, (x, y) -> x.multiplier >= y.multiplier ? x : y);
            found = true;
        }
        Account old = accounts.remove(from);
        if (old != null) {
            Account now = account(to);
            now.name = now.name.isEmpty() ? old.name : now.name;
            old.earned.forEach((k, v) -> now.earned.merge(k, v, Market::add));
            now.sold += old.sold;
            now.seasonSold += old.seasonSold;
            now.lastTime = Math.max(now.lastTime, old.lastTime);
            found = true;
        }
        for (Sale s : unsure.values()) {
            if (s.player.equals(from)) {
                s.player = to;
                found = true;
            }
        }
        List<Sale> doubts = doubtful.remove(from);
        if (doubts != null) {
            doubtful.computeIfAbsent(to, k -> new ArrayList<>()).addAll(doubts);
            found = true;
        }
        if (found) {
            dirty = true;
            write("M", from, to);
        }
        return found;
    }

    // ---------------------------------------------------------------- the snapshot

    public synchronized boolean dirty() {
        return dirty;
    }

    /**
     * @param position asked while nothing can be written: snapshot and log fit together exactly
     * @return null when a sale is going on right now, try again
     */
    public synchronized YamlConfiguration snapshot(Supplier<String> position) {
        if (open > 0) {
            return null;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.options().header("BuyerFy writes this file itself. Prices and limits are set in items.yml and season.yml.");
        y.set("log", position.get());
        y.set("rotation.id", rotation);
        y.set("rotation.next", next);
        y.set("rotation.prices", text(prices));
        y.set("rotation.previous", text(previous));
        y.set("hot.key", hot);
        y.set("hot.until", hotNext);
        y.set("season.week", week);
        y.set("season.roll", roll);
        y.set("season.prices", text(seasonPrices));
        List<String> lines = new ArrayList<>();
        seasonal.values().forEach(g -> lines.add(g.line()));
        y.set("season.goods", lines);
        List<String> demand = new ArrayList<>();
        drops.forEach((k, d) -> {
            if (d[0] > 0) {
                demand.add(k + "|" + d[0] + "|" + (long) d[1]);
            }
        });
        y.set("demand", demand);
        y.set("day", day);
        used(y, "used.rotation", usedRotation);
        used(y, "used.day", usedDay);
        used(y, "used.week", usedWeek);
        boosters.forEach((id, b) -> y.set("boosters." + id, b.multiplier + "|" + b.until));
        accounts.forEach((id, a) -> y.set("players." + id, String.join("|", a.name.replace('|', ' '), String.valueOf(a.sold), String.valueOf(a.seasonSold),
                String.valueOf(a.lastTime), text(a.earned))));
        List<String> rest = new ArrayList<>();
        unsure.values().forEach(s -> rest.add(s.line()));
        y.set("unsettled", rest);
        List<String> back = new ArrayList<>();
        doubtful.values().forEach(list -> list.forEach(s -> back.add(s.line())));
        y.set("doubtful", back);
        dirty = false;
        return y;
    }

    /** The snapshot could not be written. */
    public synchronized void unsaved() {
        dirty = true;
    }

    private static void used(YamlConfiguration y, String path, Map<UUID, Map<String, Integer>> used) {
        used.forEach((id, mine) -> y.set(path + "." + id, text(mine)));
    }

    /** Before the log is read and before {@link #configure}. @return what could not be read */
    public synchronized List<String> load(YamlConfiguration y) {
        List<String> bad = new ArrayList<>();
        part(bad, "rotation", () -> {
            Map<String, Double> now = numbers(y.getString("rotation.prices", ""));
            previous.putAll(numbers(y.getString("rotation.previous", "")));
            prices.putAll(now);
            rotation = y.getLong("rotation.id");
            next = y.getLong("rotation.next");
            hot = y.getString("hot.key", "");
            hotNext = y.getLong("hot.until");
        });
        part(bad, "season", () -> {
            String w = y.getString("season.week", "");
            if (!w.isEmpty()) {
                List<String> f = new ArrayList<>(Arrays.asList("W", w + (y.getInt("season.roll") > 0 ? "#" + y.getInt("season.roll") : ""), y.getString("season.prices", "")));
                f.addAll(y.getStringList("season.goods"));
                replayWeek(f.toArray(new String[0]));
            }
        });
        for (String line : y.getStringList("demand")) {
            part(bad, "demand: " + line, () -> {
                String[] f = line.split("\\|");
                drops.put(f[0], new double[] {Double.parseDouble(f[1]), Double.parseDouble(f[2])});
            });
        }
        day = y.getString("day", "");
        each(y, "used.rotation", bad, (id, v) -> numbers(v).forEach((k, n) -> use(usedRotation, id, k, n.intValue())));
        each(y, "used.day", bad, (id, v) -> numbers(v).forEach((k, n) -> use(usedDay, id, k, n.intValue())));
        each(y, "used.week", bad, (id, v) -> numbers(v).forEach((k, n) -> use(usedWeek, id, k, n.intValue())));
        each(y, "boosters", bad, (id, v) -> {
            String[] f = v.split("\\|");
            boosters.put(id, new Booster(Double.parseDouble(f[0]), Long.parseLong(f[1])));
        });
        each(y, "players", bad, (id, v) -> {
            String[] f = v.split("\\|", -1);
            Account a = new Account();
            a.name = f[0];
            a.sold = Long.parseLong(f[1]);
            a.seasonSold = Long.parseLong(f[2]);
            a.lastTime = Long.parseLong(f[3]);
            a.earned.putAll(numbers(f[4]));
            accounts.put(id, a);
        });
        for (String line : y.getStringList("doubtful")) {
            part(bad, "doubtful: " + line, () -> doubt(line.split("\t", -1)));
        }
        for (String line : y.getStringList("unsettled")) {
            part(bad, "unsettled: " + line, () -> {
                Sale s = Sale.read(line.split("\t", -1));
                unsure.put(s.id, s);
            });
        }
        return bad;
    }

    private interface Entry {
        void on(UUID id, String value);
    }

    private static void part(List<String> bad, String what, Runnable read) {
        try {
            read.run();
        } catch (RuntimeException e) {
            bad.add(what);
        }
    }

    private static void each(YamlConfiguration y, String path, List<String> bad, Entry entry) {
        ConfigurationSection s = y.getConfigurationSection(path);
        if (s != null) {
            for (String key : s.getKeys(false)) {
                part(bad, path + ": " + key, () -> entry.on(UUID.fromString(key), String.valueOf(s.get(key))));
            }
        }
    }

    /** key=value pairs for support and tests. */
    public synchronized String describe(UUID player, long now) {
        List<String> down = new ArrayList<>();
        drops.forEach((k, d) -> {
            if (drop(k, now) > 0) {
                down.add(k + "=" + Math.round(drop(k, now) * 1000) / 1000D);
            }
        });
        return "rotation=" + rotation + " next=" + rotationTime(now) / 1000 + " offered=" + prices.size() + " hot=" + hot + " week=" + week()
                + " seasonnext=" + seasonTime(now) / 1000 + " season={" + text(seasonPrices) + "} demand={" + String.join(",", down) + "} open=" + open
                + " unsettled=" + unsure.size() + " usedrotation={" + text(usedRotation.getOrDefault(player, Collections.emptyMap()))
                + "} usedday={" + text(usedDay.getOrDefault(player, Collections.emptyMap())) + "} usedweek={" + text(usedWeek.getOrDefault(player, Collections.emptyMap())) + "}";
    }
}
