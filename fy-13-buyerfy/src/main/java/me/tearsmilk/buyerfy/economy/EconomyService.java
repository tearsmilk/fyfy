package me.tearsmilk.buyerfy.economy;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** Resolves currency names from the config to a working economy. */
public final class EconomyService {

    private final Map<String, Economy> all = new LinkedHashMap<>();
    private final BuiltInEconomy builtIn;
    private final Economy rubies = new RubiesEconomy();
    private final Economy pebbles = new PebblesEconomy();
    private String preferred = "auto";

    public EconomyService(File folder, Logger logger) {
        this.builtIn = new BuiltInEconomy(folder, logger);
        for (Economy e : new Economy[] {new VaultEconomy(), new StartyEconomy(), new CmiEconomy(), new PointsEconomy(), builtIn}) {
            all.put(e.id(), e);
        }
    }

    public void configure(String provider, double startBalance) {
        this.preferred = provider.toLowerCase(Locale.ROOT).trim();
        builtIn.startBalance(startBalance);
    }

    public BuiltInEconomy builtIn() {
        return builtIn;
    }

    /**
     * @param currency a per-item currency, or null/"default" for the configured one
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
        Economy e = id.equals(rubies.id()) ? rubies : id.equals(pebbles.id()) ? pebbles : all.get(id);
        return e != null && e.available() ? e : null;
    }
}
