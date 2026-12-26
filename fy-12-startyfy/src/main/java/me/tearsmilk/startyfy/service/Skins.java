package me.tearsmilk.startyfy.service;

import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

/** Skins by the name of a licence. */
public interface Skins {

    /** The skin of this licence name from the cache or the official service; null inside when there is none. Any thread, also for the answer. */
    CompletableFuture<Skin> find(String name);

    /** What this online player wears now, or null. Any thread. */
    Skin of(Player player);
}
