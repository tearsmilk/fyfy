package me.tearsmilk.bossfy.api;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightManager;
import me.tearsmilk.bossfy.fight.FightRequest;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;

/** For other plugins. Everything here may be called from any thread. */
public final class BossFyApi {

    private BossFyApi() {}

    private static BossFyPlugin plugin() {
        return JavaPlugin.getPlugin(BossFyPlugin.class);
    }

    /** Fights going on now, countdowns included. */
    public static Collection<Fight> fights() {
        return plugin().fights().all();
    }

    /** The fight in this arena, or null. */
    public static Fight fight(String arena) {
        return plugin().fights().in(arena);
    }

    /** Is this entity a boss, a guard or another part of a fight? */
    public static boolean isOurs(Entity entity) {
        return plugin().entities().fight(entity) != null;
    }

    /**
     * Ask for a boss. @param boss id, or null for a random one; @param arena id, or null for a free one
     *
     * @return what will happen; REFUSED when there is no such boss or arena
     */
    public static FightManager.Answer start(String boss, String arena) {
        BossFyPlugin p = plugin();
        if (boss != null && p.bosses().get(boss) == null) {
            return FightManager.Answer.REFUSED;
        }
        return p.fights().submit(new FightRequest(p.bosses().get(boss), arena, FightRequest.Source.API, null, null, -1));
    }
}
