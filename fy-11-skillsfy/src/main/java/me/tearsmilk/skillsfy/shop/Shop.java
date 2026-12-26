package me.tearsmilk.skillsfy.shop;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.booster.Boosters;
import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.item.SavedItems;
import me.tearsmilk.skillsfy.item.SkillItems;
import me.tearsmilk.skillsfy.logic.Price;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Span;
import me.tearsmilk.skillsfy.perk.PerkModule;
import me.tearsmilk.skillsfy.reward.Claims;
import me.tearsmilk.skillsfy.reward.Rewards;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Things for money, shop.yml, and the reset of perks. */
public final class Shop implements Money.Goods, Listener {

    private static final List<String> KINDS = Arrays.asList("booster", "global-booster", "points", "item", "commands");
    private static final List<String> KEYS = Arrays.asList("kind", "name", "lore", "icon", "price", "permission", "limit", "skill", "multiplier", "time", "points", "items", "commands");
    private static final String OFFER = "offer:";
    private static final String RESET = "reset:";

    private static final class Offer {
        String id;
        String kind;
        String name;
        List<String> lore;
        String icon;
        Price price;
        String permission;
        int limit;
        String skill;
        double multiplier;
        long time;
        int points;
        List<String> items;
        List<String> commands;

        private String fill(String text, SkillsFyPlugin plugin, Boosters boosters) {
            return text.replace("{skill}", boosters.skill(skill)).replace("{multiplier}", Scale.text(multiplier)).replace("{time}", plugin.messages().time(time))
                    .replace("{points}", String.valueOf(points));
        }
    }

    private final SkillsFyPlugin plugin;
    private final PerkModule perks;
    private final Boosters boosters;
    private final SavedItems saved;
    private final SkillItems own;
    private final Claims claims;
    private final Money money;
    private volatile Map<String, Offer> offers = Collections.emptyMap();
    private volatile Price reset = new Price(0, null);
    private volatile double perPoint;

    public Shop(SkillsFyPlugin plugin, PerkModule perks, Boosters boosters, SavedItems saved, SkillItems own, Claims claims) {
        this.plugin = plugin;
        this.perks = perks;
        this.boosters = boosters;
        this.saved = saved;
        this.own = own;
        this.claims = claims;
        this.money = new Money(plugin, this);
    }

    public void reload(Problems problems) {
        try {
            reset = Price.parse(plugin.getConfig().get("reset.price"));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml: reset.price", e.getMessage());
        }
        perPoint = Math.max(0, plugin.getConfig().getDouble("reset.per-point"));
        Map<String, Offer> next = new LinkedHashMap<>();
        ConfigurationSection all = plugin.read("shop.yml").getConfigurationSection("offers");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            try {
                next.put(id, read(id, all.getConfigurationSection(id), problems));
            } catch (IllegalArgumentException e) {
                problems.add("shop.yml: " + id, e.getMessage());
            }
        }
        offers = next;
    }

    private Offer read(String id, ConfigurationSection y, Problems problems) {
        if (y == null) {
            throw new IllegalArgumentException("is not a section");
        }
        for (String key : y.getKeys(false)) {
            if (!KEYS.contains(key)) {
                problems.add("shop.yml: " + id, key + " is not known, possible: " + String.join(", ", KEYS));
            }
        }
        Offer o = new Offer();
        o.id = id;
        o.kind = y.getString("kind", "");
        if (!KINDS.contains(o.kind)) {
            throw new IllegalArgumentException("kind: \"" + o.kind + "\", possible: " + String.join(", ", KINDS));
        }
        o.name = y.getString("name", id);
        o.lore = y.getStringList("lore");
        o.icon = y.getString("icon", "PAPER");
        o.price = Price.parse(y.get("price"));
        o.permission = y.getString("permission", "");
        o.limit = Math.max(0, y.getInt("limit"));
        o.skill = y.getString("skill", "*");
        o.points = y.getInt("points");
        o.multiplier = y.getDouble("multiplier");
        o.items = y.getStringList("items");
        o.commands = y.getStringList("commands");
        if (o.kind.endsWith("booster")) {
            o.time = Span.parse(y.get("time"));
            if (!(o.multiplier > 1)) {
                throw new IllegalArgumentException("multiplier must be greater than 1");
            }
            if (!o.skill.equals("*") && plugin.engine().skill(o.skill) == null) {
                throw new IllegalArgumentException("skill: there is no \"" + o.skill + "\"");
            }
        }
        if (o.kind.equals("points") && o.points < 1 || o.kind.equals("item") && o.items.isEmpty() || o.kind.equals("commands") && o.commands.isEmpty()) {
            throw new IllegalArgumentException((o.kind.equals("item") ? "items" : o.kind) + " is missing");
        }
        for (String line : o.items) {
            saved.check(line, own);
        }
        return o;
    }

    private static int bought(Data d, Offer o) {
        return (int) (long) d.stats.getOrDefault("bought " + o.id, 0L);
    }

    // ---------------------------------------------------------------- for the menus

    private String missing(Player p, Offer o) {
        if (!p.hasPermission("skillsfy.shop") || !o.permission.isEmpty() && !p.hasPermission(o.permission)) {
            return plugin.messages().line(p, "shop.no-permission");
        }
        if (o.limit > 0 && bought(plugin.data().get(p).view(), o) >= o.limit) {
            return plugin.messages().line(p, "shop.limit", "limit", String.valueOf(o.limit));
        }
        if (o.price.amount > 0 && plugin.economy().resolve(o.price.currency) == null) {
            return plugin.messages().line(p, "shop.no-economy");
        }
        return money.enough(p, o.price) ? null : plugin.messages().line(p, "shop.no-money", "price", money.text(o.price));
    }

    public List<Features.Offer> offers(Player p) {
        List<Features.Offer> out = new ArrayList<>();
        Collection<Offer> all = offers.values();
        for (Offer o : all) {
            String missing = missing(p, o);
            List<String> lore = new ArrayList<>();
            o.lore.forEach(line -> lore.add(o.fill(line, plugin, boosters)));
            out.add(new Features.Offer() {
                @Override
                public String id() {
                    return o.id;
                }

                @Override
                public String kind() {
                    return o.kind;
                }

                @Override
                public String name() {
                    return o.fill(o.name, plugin, boosters);
                }

                @Override
                public List<String> lore() {
                    return lore;
                }

                @Override
                public String icon() {
                    return o.icon;
                }

                @Override
                public String price() {
                    return o.price.amount <= 0 ? plugin.messages().line(p, "shop.free") : money.text(o.price);
                }

                @Override
                public String missing() {
                    return missing;
                }
            });
        }
        return out;
    }

    public List<String> ids() {
        return new ArrayList<>(offers.keySet());
    }

    // ---------------------------------------------------------------- buying

    public void buy(Player p, String id, Consumer<Boolean> then) {
        Offer o = offers.get(id);
        String missing = o == null ? plugin.messages().line(p, "shop.gone") : missing(p, o);
        if (missing != null) {
            p.sendMessage(plugin.messages().line(p, "prefix") + missing);
            then.accept(false);
            return;
        }
        boolean ok = tell(p, money.take(p, o.price, OFFER + id), o.price);
        if (ok) {
            plugin.messages().send(p, "shop.bought", "name", me.tearsmilk.skillsfy.util.Messages.format(p, o.fill(o.name, plugin, boosters)), "price", o.price.amount <= 0 ? plugin.messages().line(p, "shop.free") : money.text(o.price));
        }
        then.accept(ok);
    }

    private boolean tell(Player p, Money.Outcome out, Price price) {
        switch (out) {
            case DONE:
                return true;
            case NO_ECONOMY:
                plugin.messages().send(p, "shop.no-economy");
                break;
            case NOT_ENOUGH:
                plugin.messages().send(p, "shop.no-money", "price", money.text(price));
                break;
            case REFUSED:
                plugin.messages().send(p, "shop.refused");
                break;
            default:
                plugin.messages().send(p, "data.closed");
        }
        return false;
    }

    @Override
    public void outside(Player p, String what, String id) {
        Offer o = what.startsWith(OFFER) ? offers.get(what.substring(OFFER.length())) : null;
        if (o != null && o.kind.equals("global-booster")) {
            boosters.give(null, id, o.skill, o.multiplier, o.time, p.getName());
            plugin.data().saveNow(plugin.data().server());
        }
    }

    @Override
    public boolean inside(Data d, String what, String id) {
        if (what.startsWith(RESET)) {
            String skill = what.substring(RESET.length());
            perks.reset(d, skill.equals("*") ? null : skill);
            return true;
        }
        Offer o = offers.get(what.substring(OFFER.length()));
        if (o == null) {
            return false;
        }
        d.stats.merge("bought " + o.id, 1L, Long::sum);
        if (o.kind.equals("booster")) {
            Boosters.add(d, id, o.skill, o.multiplier, o.time, "shop");
        }
        d.points += o.kind.equals("points") ? o.points : 0;
        if (o.kind.equals("item")) {
            o.items.forEach(line -> claims.add(d, line, "shop:" + o.id));
        }
        return true;
    }

    @Override
    public void after(Player p, String what) {
        Offer o = what.startsWith(OFFER) ? offers.get(what.substring(OFFER.length())) : null;
        if (o == null) {
            return;
        }
        if (o.kind.equals("booster")) {
            boosters.started(p, o.skill, o.multiplier, o.time);
        } else if (o.kind.equals("item")) {
            claims.take(p, null);
            int left = plugin.data().get(p).view().claims.size();
            if (left > 0) {
                plugin.messages().send(p, "claim.waiting", "count", String.valueOf(left));
            }
        }
        Rewards.run(plugin, p, o.commands, "player", p.getName(), "uuid", p.getUniqueId().toString());
    }

    /** After the data of the player was checked. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        if (!money.settle(e.getPlayer())) {
            plugin.getLogger().warning(e.getPlayer().getName() + ": an interrupted payment is still open, the shop is closed for him until its economy works.");
        }
    }

    // ---------------------------------------------------------------- perks back into points

    private Price resetPrice(int points) {
        return new Price(Math.round((reset.amount + perPoint * points) * 100) / 100D, reset.currency);
    }

    /** "" when it costs nothing */
    public String resetPrice(Player p, String skill) {
        Price price = resetPrice(perks.spent(plugin.data().get(p).view(), skill));
        return price.amount <= 0 ? "" : money.text(price);
    }

    public void reset(Player p, String skill, boolean free, Consumer<Boolean> then) {
        int points = perks.spent(plugin.data().get(p).view(), skill);
        if (!free && !p.hasPermission("skillsfy.reset")) {
            plugin.messages().send(p, "command.no-permission");
        } else if (points <= 0) {
            plugin.messages().send(p, "reset.nothing");
        } else {
            Price price = free ? new Price(0, null) : resetPrice(points);
            if (tell(p, money.take(p, price, RESET + (skill == null ? "*" : skill)), price)) {
                plugin.messages().send(p, "reset.done", "points", String.valueOf(points), "skill", boosters.skill(skill == null ? "*" : skill));
                then.accept(true);
                return;
            }
        }
        then.accept(false);
    }
}
