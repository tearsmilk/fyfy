package me.tearsmilk.rainfy.economy;

import java.io.File;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** Resolves currency names from the config to a working economy. */
public final class EconomyService {

    private final Map<String, Economy> all = new LinkedHashMap<>();
    private final BuiltInEconomy builtIn;
    private volatile Map<String, String> formats = new HashMap<>();
    private volatile String preferred = "auto";

    public EconomyService(File folder, Logger logger) {
        this.builtIn = new BuiltInEconomy(folder, logger);
        for (Economy e : new Economy[] {new VaultEconomy(), new CmiEconomy(), new PointsEconomy(), builtIn}) {
            all.put(e.id(), e);
        }
    }

    /** @param formats economy id to a text with {amount} */
    public void configure(String provider, double startBalance, Map<String, String> formats) {
        this.preferred = provider.toLowerCase(Locale.ROOT).trim();
        this.formats = new HashMap<>(formats);
        builtIn.startBalance(startBalance);
    }

    /** Names for the config. */
    public Iterable<String> ids() {
        return all.keySet();
    }

    public BuiltInEconomy builtIn() {
        return builtIn;
    }

    /**
     * @param currency a per-rain currency, or null/"default" for the configured one
     * @return the economy, or null when the one asked for is not installed. A named
     *         economy never silently turns into another one.
     */
    public Economy resolve(String currency) {
        String id = currency == null || currency.isEmpty() || currency.equalsIgnoreCase("default")
                ? preferred : currency.toLowerCase(Locale.ROOT).trim();
        if (id.equals("auto")) {
            for (Economy e : all.values()) {
                if (e.available()) {
                    return e;
                }
            }
        }
        Economy e = all.get(id);
        return e != null && e.available() ? e : null;
    }

    /** Whether the config names an economy this plugin knows, installed or not. */
    public boolean known(String currency) {
        String id = currency == null ? "" : currency.toLowerCase(Locale.ROOT).trim();
        return id.isEmpty() || id.equals("default") || id.equals("auto") || all.containsKey(id);
    }

    /** "1 500$" in the style configured for this economy. */
    public String money(Economy economy, double amount) {
        String number = amount == Math.rint(amount) ? String.format(Locale.US, "%,.0f", amount).replace(',', ' ')
                : String.format(Locale.US, "%,.2f", amount).replace(',', ' ');
        String format = economy == null ? null : formats.get(economy.id());
        return (format == null ? "{amount}$" : format).replace("{amount}", number);
    }
}
