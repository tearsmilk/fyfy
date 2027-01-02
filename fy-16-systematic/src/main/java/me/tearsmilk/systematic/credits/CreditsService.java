package me.tearsmilk.systematic.credits;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.Credits;
import me.tearsmilk.systematic.api.CreditsChangeEvent;
import me.tearsmilk.systematic.exchange.Ledger;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.util.UUID;
import java.util.logging.Level;

/** Credits in the journal of the exchange: a change is one line there, written before it counts. */
public final class CreditsService implements Credits {

    private final SystematicPlugin plugin;
    private final Ledger ledger;

    public CreditsService(SystematicPlugin plugin, Ledger ledger) {
        this.plugin = plugin;
        this.ledger = ledger;
    }

    @Override
    public boolean isReady() {
        return true;
    }

    @Override
    public long balance(UUID player) {
        return player == null ? 0 : ledger.credits(player);
    }

    @Override
    public long give(UUID player, String name, long amount, String reason) {
        return amount < 1 ? -1 : change(player, name, amount, reason);
    }

    @Override
    public long take(UUID player, String name, long amount, String reason) {
        return amount < 1 ? -1 : change(player, name, -amount, reason);
    }

    /** Somebody else has changed his credits in the journal (the exchange): the event follows. */
    public void changed(UUID player, long before, long after, String reason) {
        if (before == after) {
            return;
        }
        CreditsChangeEvent event = new CreditsChangeEvent(player, before, after, reason == null ? "" : reason);
        if (Bukkit.isPrimaryThread()) {
            Bukkit.getPluginManager().callEvent(event);
        } else {
            plugin.sched().globalLater(() -> Bukkit.getPluginManager().callEvent(event), 1L);
        }
    }

    private long change(UUID player, String name, long delta, String reason) {
        if (player == null) {
            return -1;
        }
        long before;
        long after;
        try {
            synchronized (ledger) {
                before = ledger.credits(player);
                after = ledger.credits(player, name, delta, reason);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, the credits of " + (name == null ? player : name) + " are as they were", e);
            return -1;
        }
        if (after >= 0) {
            CreditsChangeEvent event = new CreditsChangeEvent(player, before, after, reason == null ? "" : reason);
            if (Bukkit.isPrimaryThread()) {
                Bukkit.getPluginManager().callEvent(event);
            } else {
                plugin.sched().globalLater(() -> Bukkit.getPluginManager().callEvent(event), 1L);
            }
        }
        return after;
    }
}
