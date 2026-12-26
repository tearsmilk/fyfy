package me.tearsmilk.chestfy.shop;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.chest.Session;
import me.tearsmilk.chestfy.chest.SlotService;
import me.tearsmilk.chestfy.economy.BuiltInEconomy;
import me.tearsmilk.chestfy.economy.Economy;
import me.tearsmilk.chestfy.economy.UnknownPaymentException;
import me.tearsmilk.chestfy.storage.BrokenStorageException;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** The one place where money is exchanged for slots: menu and /cfy buy both end here. */
public final class Purchases {

    /** More slots than this are never sold at once, whatever the config says. */
    private static final int HARD_MAX = 100_000;

    /** A currency that works right now, with its prices. */
    static final class Offer {
        final Economy economy;
        private final Price price;

        Offer(Economy economy, Price price) {
            this.economy = economy;
            this.price = price;
        }

        double price(int bought, int amount) {
            return price.of(bought, amount, economy.whole());
        }
    }

    private final ChestFyPlugin plugin;
    private final BuyMenu menu;
    /** Players with a running purchase: a second one waits for nothing, it is refused. */
    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();

    private volatile boolean enabled;
    private volatile int maxAmount;
    private volatile List<Integer> amounts = Collections.emptyList();
    private volatile Map<String, Price> prices = Collections.emptyMap();
    private volatile Map<String, String> formats = Collections.emptyMap();
    /** The console hears about a missing currency once, not at every click of every player. */
    private volatile boolean warned;

    public Purchases(ChestFyPlugin plugin) {
        this.plugin = plugin;
        this.menu = new BuyMenu(plugin, this);
    }

    /** At start and at every reload, after config.yml was read. */
    public void load() {
        FileConfiguration c = plugin.getConfig();
        maxAmount = Math.max(1, Math.min(HARD_MAX, c.getInt("shop.max-amount", 1000)));
        List<Integer> offered = new ArrayList<>();
        for (int amount : c.getIntegerList("shop.amounts")) {
            if (amount > 0 && amount <= maxAmount && !offered.contains(amount) && offered.size() < 6) {
                offered.add(amount);
            }
        }
        amounts = offered;
        Map<String, Price> found = new LinkedHashMap<>();
        ConfigurationSection section = c.get("shop.prices", null) == null && c.getDefaults() != null
                ? c.getDefaults().getConfigurationSection("shop.prices") : c.getConfigurationSection("shop.prices");
        if (section != null) {
            for (String currency : section.getKeys(false)) {
                ConfigurationSection price = section.getConfigurationSection(currency);
                try {
                    if (price == null) {
                        throw new IllegalArgumentException("no base price");
                    }
                    found.put(currency.toLowerCase(Locale.ROOT), new Price(price));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("config.yml, shop.prices." + currency + ": " + e.getMessage()
                            + ". Slots are not sold for this currency");
                }
            }
        }
        prices = found;
        Map<String, String> texts = new LinkedHashMap<>();
        for (String id : new String[] {"vault", "cmi", "playerpoints", "builtin"}) {
            String text = c.getString("economy.format." + id);
            texts.put(id, text == null ? "{amount}" : text);
        }
        formats = texts;
        warned = false;
        // With an unreadable config.yml the prices are not the ones of the owner.
        enabled = c.getBoolean("shop.enabled", true) && !plugin.configBroken();
    }

    // ---- what is for sale ----------------------------------------------------------------

    /** The currencies of shop.prices that are installed, in the order of the config; empty when nothing is sold. */
    List<Offer> offers() {
        List<Offer> offers = new ArrayList<>();
        if (enabled) {
            for (Map.Entry<String, Price> e : prices.entrySet()) {
                Economy economy = plugin.economy().resolve(e.getKey());
                boolean twice = false;
                for (Offer o : offers) {
                    twice |= o.economy == economy;
                }
                if (economy != null && !twice) {
                    offers.add(new Offer(economy, e.getValue()));
                }
            }
        }
        return offers;
    }

    /** Names for /cfy buy, and the currencies /cfy balance shows. */
    public List<String> currencies() {
        List<String> ids = new ArrayList<>();
        for (Offer o : offers()) {
            ids.add(o.economy.id());
        }
        return ids;
    }

    List<Integer> amounts() {
        return amounts;
    }

    int maxAmount() {
        return maxAmount;
    }

    /**
     * What this many more slots cost the owner in every offered currency, for the locked slot and
     * the placeholders; empty when they cannot be bought. One slot means the next one that opens: while a
     * rank covers the bought ones (minimum mode), that takes several.
     */
    public String price(Storage storage, int wanted) {
        int needed = plugin.slots().neededToGrow(storage);
        int amount = wanted == 1 ? needed : wanted;
        StringBuilder out = new StringBuilder();
        if (amount >= needed && amount <= maxAmount && plugin.slots().ownRoom(storage) >= amount) {
            for (Offer o : offers()) {
                out.append(out.length() == 0 ? "" : " / ").append(money(o.economy, o.price(storage.purchased(), amount)));
            }
        }
        return out.toString();
    }

    /**
     * What the owner lacks for the next slot, in every offered currency; empty when one of them is enough.
     * On the player's thread.
     */
    public String missing(Player owner, Storage storage) {
        int amount = plugin.slots().neededToGrow(storage);
        StringBuilder out = new StringBuilder();
        for (Offer o : offers()) {
            double price = o.price(storage.purchased(), amount);
            double balance = o.economy.balance(owner);
            if (balance >= price) {
                return "";
            }
            out.append(out.length() == 0 ? "" : " / ").append(missing(o.economy, price, balance));
        }
        return out.toString();
    }

    /** Up to the next cent, so that nobody reads "0 is missing". */
    String missing(Economy economy, double price, double balance) {
        return money(economy, Math.ceil((price - balance) * 100D - 1e-4) / 100D);
    }

    public String money(Economy economy, double amount) {
        String number = Double.isInfinite(amount) ? "∞"
                : String.format(Locale.US, amount == Math.rint(amount) ? "%,.0f" : "%,.2f", amount).replace(',', ' ');
        return formats.getOrDefault(economy.id(), "{amount}").replace("{amount}", number);
    }

    // ---- the menu ------------------------------------------------------------------------

    /** A locked slot of the storage menu was clicked (storage slot from 0); on the player's thread, menus may be opened. */
    public void clickLocked(Player player, Session session, int slot, ClickType click) {
        boolean mouse = click == ClickType.LEFT || click == ClickType.RIGHT || click.isShiftClick();
        // Somebody trying to put an item there wants to store it, not to see a shop.
        if (mouse && Storage.isEmpty(player.getItemOnCursor())) {
            open(player, session, slot - plugin.slots().capacity(session.storage) + plugin.slots().neededToGrow(session.storage));
        }
    }

    /** The button chest.buttons.buy of menus.yml. */
    public void clickButton(Player player, Session session, ClickType click) {
        open(player, session, 0);
    }

    private void open(Player player, Session session, int upTo) {
        if (!session.own) {
            plugin.messages().send(player, "shop.not-own");
        } else {
            open(player, upTo, session.page());
        }
    }

    /**
     * Open the purchase menu. On the player's thread, outside of an inventory click.
     *
     * @param upTo an extra amount to offer, 0 for none
     * @param page page of the storage to return to; -1 when it was not open, then going there counts as a new
     *             opening by command
     */
    public void open(Player player, int upTo, int page) {
        String refusal = refusal(player);
        if (refusal != null) {
            plugin.messages().send(player, refusal);
        } else if (plugin.storages().loaded(player.getUniqueId()) == null) {
            plugin.messages().send(player, "open.failed");
        } else {
            menu.open(player, upTo, page);
        }
    }

    private String refusal(Player player) {
        if (!player.hasPermission("chestfy.use") || !player.hasPermission("chestfy.buy")) {
            return "general.no-permission";
        }
        if (!enabled) {
            return "shop.disabled";
        }
        if (offers().isEmpty()) {
            if (!warned) {
                warned = true;
                plugin.getLogger().warning("No currency of shop.prices is available, nothing can be sold");
            }
            return "shop.no-economy";
        }
        return null;
    }

    // ---- paying --------------------------------------------------------------------------

    /**
     * Sell slots for the player's own storage. On the player's thread.
     *
     * @param currency economy id, or null for the first one offered
     * @param shown    the price the player saw, nothing else is ever charged; NaN when none was shown
     * @param after    runs on the player's thread once it is over, bought or not; not when the player left
     */
    public void buy(Player player, int amount, String currency, double shown, Runnable after) {
        String refusal = refusal(player);
        if (refusal != null) {
            plugin.messages().send(player, refusal);
            after.run();
            return;
        }
        if (amount < 1 || amount > maxAmount) {
            plugin.messages().send(player, "shop.bad-amount", "max", String.valueOf(maxAmount));
            after.run();
            return;
        }
        Offer offer = null;
        for (Offer o : offers()) {
            if (offer == null && (currency == null || o.economy.id().equalsIgnoreCase(currency))) {
                offer = o;
            }
        }
        if (offer == null) {
            plugin.messages().send(player, "shop.no-currency", "currencies", String.join(", ", currencies()));
            after.run();
            return;
        }
        Offer chosen = offer;
        UUID id = player.getUniqueId();
        if (!busy.add(id)) {
            plugin.messages().send(player, "shop.busy");
            return; // the running purchase redraws the menu
        }
        plugin.storages().acquire(id).whenComplete((storage, error) -> {
            if (error != null) {
                busy.remove(id);
                plugin.sched().entity(player, () -> plugin.messages().send(player,
                        error instanceof BrokenStorageException ? "open.broken" : "open.failed"), () -> { });
                return;
            }
            plugin.sched().entity(player, () -> {
                Consumer<Player> answer;
                try {
                    answer = pay(player, storage, amount, chosen, shown);
                } finally {
                    busy.remove(id);
                    plugin.storages().release(storage);
                }
                answer.accept(player);
                after.run();
            }, () -> {
                busy.remove(id);
                plugin.storages().release(storage);
            });
        });
    }

    /** Take the money and give the slots in one go. The storage is held. @return what to tell the player */
    private Consumer<Player> pay(Player player, Storage storage, int amount, Offer offer, double shown) {
        SlotService slots = plugin.slots();
        Economy economy = offer.economy;
        slots.updatePermission(player, storage);
        double price;
        synchronized (storage) {
            String[] refusal = check(storage, amount);
            if (refusal != null) {
                return tell(refusal);
            }
            price = offer.price(storage.purchased(), amount);
        }
        if (!Double.isNaN(shown) && Math.abs(price - shown) > 0.001D) {
            return tell("shop.price-changed", "price", money(economy, price));
        }
        double balance = economy.balance(player);
        if (!(balance >= price) || Double.isInfinite(price)) { // also when an economy answers NaN
            return tell("shop.no-money", "price", money(economy, price), "balance", money(economy, balance));
        }
        BuiltInEconomy own = price > 0D && economy == plugin.economy().builtIn() ? plugin.economy().builtIn() : null;
        long payment = own == null ? 0L : own.pay(player, price, storage.payment());
        try {
            if (own != null ? payment == 0L : price > 0D && !economy.withdraw(player, price)) {
                return tell("shop.failed");
            }
        } catch (UnknownPaymentException e) {
            plugin.getLogger().severe("PAYMENT UNKNOWN: " + economy.id() + " broke while " + player.getName() + " paid "
                    + money(economy, price) + " for " + amount + " slots (" + e.getMessage() + "). No slots were given; balance before: "
                    + money(economy, balance) + ", now: " + money(economy, economy.balance(player)) + ". Compare and pay back by hand if needed");
            return tell("shop.unknown", "price", money(economy, price));
        }
        // The lock was open while paying: an admin may have filled the storage up to the limit meanwhile.
        String[] refusal;
        boolean given = false;
        boolean refunded = true;
        try {
            synchronized (storage) {
                refusal = check(storage, amount);
                if (refusal == null) {
                    slots.give(storage, amount);
                    storage.purchased(storage.purchased() + amount);
                    if (own != null) {
                        storage.payment(payment); // the money is on the disk before this is, see BuiltInEconomy
                    }
                    given = true;
                }
            }
        } finally {
            if (own != null && !given) {
                own.close(player.getUniqueId(), payment, true);
            } else {
                refunded = given || price <= 0D || economy.deposit(player, price);
            }
            if (!refunded) {
                plugin.getLogger().severe("REFUND FAILED: " + player.getName() + " paid " + money(economy, price) + " ("
                        + economy.id() + ") for " + amount + " slots and got none. Give the money back by hand");
            }
        }
        if (!given) {
            if (!refunded) {
                return tell("shop.refund-failed", "price", money(economy, price));
            }
            return tell(refusal);
        }
        int total = slots.capacity(storage);
        plugin.getLogger().info(player.getName() + " bought " + amount + " slots for " + money(economy, price)
                + " (" + economy.id() + "), slots now: " + total);
        plugin.storages().save(storage).thenAccept(written -> {
            if (own != null && written) {
                own.close(player.getUniqueId(), payment, false);
            }
        });
        plugin.sessions().refresh(storage);
        plugin.icons().sound(player, "buy");
        return tell("shop.bought", "amount", String.valueOf(amount), "price", money(economy, price),
                "slots", String.valueOf(total), "balance", money(economy, economy.balance(player)));
    }

    private Consumer<Player> tell(String path, String... values) {
        return player -> plugin.messages().send(player, path, values);
    }

    private Consumer<Player> tell(String[] message) {
        String[] values = new String[message.length - 1];
        System.arraycopy(message, 1, values, 0, values.length);
        return tell(message[0], values);
    }

    /** Whether these slots can really be given; otherwise the message path and its values. */
    String[] check(Storage storage, int amount) {
        SlotService slots = plugin.slots();
        int room = slots.ownRoom(storage);
        if (amount > room) {
            return new String[] {"shop.no-room", "room", String.valueOf(room)};
        }
        int needed = slots.neededToGrow(storage);
        if (amount < needed) { // minimum mode: the rank already gives more than the bought slots would
            return new String[] {"shop.rank-covers", "permission", String.valueOf(storage.permission()), "need", String.valueOf(needed)};
        }
        return null;
    }
}
