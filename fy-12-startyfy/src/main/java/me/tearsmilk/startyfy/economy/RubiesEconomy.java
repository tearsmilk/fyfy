package me.tearsmilk.startyfy.economy;

import me.tearsmilk.startyfy.api.RubiesApi;
import org.bukkit.OfflinePlayer;

import java.util.function.Supplier;

/** The second currency as a price. Only when it is asked for by name, "auto" never means it. */
final class RubiesEconomy implements Economy {

    private final Supplier<RubiesApi> rubies;

    RubiesEconomy(Supplier<RubiesApi> rubies) {
        this.rubies = rubies;
    }

    @Override
    public String id() {
        return "rubies";
    }

    @Override
    public boolean available() {
        return rubies.get().available();
    }

    @Override
    public double balance(OfflinePlayer player) {
        return rubies.get().get(player.getUniqueId());
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        return rubies.get().take(player.getUniqueId(), (long) Math.ceil(amount), "price");
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        return rubies.get().give(player.getUniqueId(), (long) Math.floor(amount), "paid back");
    }

    @Override
    public boolean whole() {
        return true;
    }
}
