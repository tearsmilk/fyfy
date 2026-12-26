package me.tearsmilk.skillsfy.shop;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.economy.Economy;
import me.tearsmilk.skillsfy.logic.Price;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

/**
 * Money for a change of the data, exactly once even when the server is killed in the middle.
 * Before the money moves, the data remembers what is bought and the balance (setting "pending":
 * "id;economy;price;balance before;what"). After a crash the balance tells whether the money had moved.
 */
public final class Money {

    private static final String PENDING = "pending";

    private static final class Pending {
        final String id;
        final String economy;
        final double price;
        final double before;
        final String what;

        Pending(String id, String economy, double price, double before, String what) {
            this.id = id;
            this.economy = economy;
            this.price = price;
            this.before = before;
            this.what = what;
        }

        static Pending read(String text) {
            String[] p = text.split(";", 5);
            try {
                return p.length == 5 ? new Pending(p[0], p[1], Double.parseDouble(p[2]), Double.parseDouble(p[3]), p[4]) : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public String toString() {
            return id + ";" + economy + ";" + price + ";" + before + ";" + what;
        }
    }

    /** What is bought, known by a short text that stays valid after a restart. */
    interface Goods {
        /** Things outside of the player's data; called again after a crash with the same id and must notice that. */
        void outside(Player player, String what, String id);

        /** @return false when it cannot be given any more: the money goes back */
        boolean inside(Data data, String what, String id);

        /** All is saved. */
        void after(Player player, String what);
    }

    enum Outcome { DONE, NO_ECONOMY, NOT_ENOUGH, REFUSED, CLOSED }

    private final SkillsFyPlugin plugin;
    private final Goods goods;

    Money(SkillsFyPlugin plugin, Goods goods) {
        this.plugin = plugin;
        this.goods = goods;
    }

    /** What is really taken: a currency without fractions rounds up. */
    private static double cost(Economy e, double price) {
        return e.whole() ? Math.ceil(price) : price;
    }

    public static String text(SkillsFyPlugin plugin, Economy e, double amount) {
        double v = e != null && e.whole() ? Math.ceil(amount) : amount;
        String s = String.format(Locale.ROOT, v == Math.rint(v) ? "%,.0f" : "%,.2f", v).replace(',', ' ');
        String format = plugin.getConfig().getString("economy.format." + (e == null ? "vault" : e.id()));
        return (format == null ? "{amount}" : format).replace("{amount}", s);
    }

    String text(Price price) {
        return text(plugin, plugin.economy().resolve(price.currency), price.amount);
    }

    boolean enough(Player player, Price price) {
        Economy e = plugin.economy().resolve(price.currency);
        return price.amount <= 0 || e != null && e.balance(player) >= cost(e, price.amount);
    }

    /** On the thread of the player, waits for the disk. */
    Outcome take(Player player, Price price, String what) {
        Profile profile = plugin.data().get(player);
        if (profile.isBroken() || !settle(player)) {
            return Outcome.CLOSED;
        }
        String id = UUID.randomUUID().toString().substring(0, 13);
        if (price.amount <= 0) {
            return give(player, profile, what, id) ? Outcome.DONE : Outcome.CLOSED;
        }
        Economy e = plugin.economy().resolve(price.currency);
        if (e == null) {
            return Outcome.NO_ECONOMY;
        }
        double cost = cost(e, price.amount);
        double before = e.balance(player);
        if (before < cost) {
            return Outcome.NOT_ENOUGH;
        }
        if (!put(profile, new Pending(id, e.id(), cost, before, what).toString())) {
            return Outcome.CLOSED;
        }
        if (!e.withdraw(player, cost)) {
            put(profile, null);
            return Outcome.REFUSED;
        }
        saveMoney(e);
        if (!give(player, profile, what, id)) {
            back(player, profile, e, cost);
            return Outcome.CLOSED;
        }
        return Outcome.DONE;
    }

    private boolean give(Player player, Profile profile, String what, String id) {
        goods.outside(player, what, id);
        if (!profile.edit(d -> {
            d.settings.remove(PENDING);
            return goods.inside(d, what, id);
        })) {
            return false;
        }
        plugin.data().saveNow(profile); // when the disk fails now, it is tried again every half a minute
        goods.after(player, what);
        return true;
    }

    private void back(Player player, Profile profile, Economy e, double cost) {
        if (!e.deposit(player, cost)) {
            plugin.getLogger().severe(player.getName() + " paid " + cost + " (" + e.id() + ") and got nothing, the money could not be given back. Give it back by hand.");
        }
        saveMoney(e);
        put(profile, null);
    }

    /**
     * Finishes what a crash interrupted.
     * @return false while something is still open, for example because its economy is missing now
     */
    boolean settle(Player player) {
        Profile profile = plugin.data().get(player);
        String text = profile.view().settings.get(PENDING);
        if (text == null) {
            return true;
        }
        Pending p = Pending.read(text);
        if (p == null) {
            return put(profile, null);
        }
        Economy e = plugin.economy().resolve(p.economy);
        if (e == null) {
            return false;
        }
        double now = e.balance(player);
        boolean moved = Math.abs(now - (p.before - p.price)) < Math.abs(now - p.before);
        plugin.getLogger().warning(player.getName() + ": a payment was interrupted (" + p.what + ", " + p.price + " " + p.economy + "). Balance before "
                + p.before + ", now " + now + ": the money had " + (moved ? "" : "not ") + "moved.");
        if (!moved) {
            return put(profile, null);
        }
        if (!give(player, profile, p.what, p.id)) {
            back(player, profile, e, p.price);
        }
        return profile.view().settings.get(PENDING) == null;
    }

    private boolean put(Profile profile, String text) {
        return profile.edit(d -> {
            if (text == null) {
                d.settings.remove(PENDING);
            } else {
                d.settings.put(PENDING, text);
            }
            return true;
        }) && plugin.data().saveNow(profile);
    }

    /** The own money is written at once; other economies save when they think it right. */
    private void saveMoney(Economy e) {
        if (e == plugin.economy().builtIn()) {
            plugin.economy().builtIn().save();
        }
    }
}
